import { Node, mergeAttributes } from '@tiptap/core';
import type { Editor } from '@tiptap/core';
import type { Node as ProseMirrorNode } from '@tiptap/pm/model';
import {
  announceToScreenReader,
  postImageDeleted,
  postImagePreview,
  type WrapMode,
} from '../bridge';
import {
  adjustWidthForWrapChange,
  clampWidthPercent,
  DEFAULT_CENTER_WIDTH_PERCENT,
  findTargetBlockIndex,
  resolveSnapWrapZone,
  wrapModeLabel,
  type BlockRect,
} from './wrapMath';

export interface WrappableImageAttrs {
  imageId: string;
  src: string;
  wrap: WrapMode;
  widthPercent: number;
  aspectRatio: number | null;
}

declare module '@tiptap/core' {
  interface Commands<ReturnType> {
    wrappableImage: {
      insertWrappableImage: (attrs: Partial<WrappableImageAttrs> & { imageId: string; src: string }) => ReturnType;
    };
  }
}

const CLOSE_SVG = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg>`;

function getTopLevelBlockRects(editor: Editor, excludePos: number): { blocks: BlockRect[]; positions: number[] } {
  const blocks: BlockRect[] = [];
  const positions: number[] = [];
  const doc = editor.state.doc;

  let index = 0;
  doc.forEach((_child, offset) => {
    positions.push(offset);
    if (offset !== excludePos) {
      const dom = editor.view.nodeDOM(offset);
      if (dom instanceof HTMLElement) {
        const rect = dom.getBoundingClientRect();
        blocks.push({
          index,
          top: rect.top,
          bottom: rect.bottom,
          height: Math.max(rect.height, 24),
        });
      }
    }
    index++;
  });

  return { blocks, positions };
}

function moveImageNodeToTopLevelIndex(
  editor: Editor,
  sourcePos: number,
  targetBlockIndex: number,
  newWrap: WrapMode,
  newWidthPercent: number
): void {
  const { state, view } = editor;
  const sourceNode = state.doc.nodeAt(sourcePos);
  if (!sourceNode || sourceNode.type.name !== 'wrappableImage') return;

  const updatedNode = sourceNode.type.create({
    ...sourceNode.attrs,
    wrap: newWrap,
    widthPercent: newWidthPercent,
  });

  // Compute target doc position BEFORE deleting source
  let targetPos = state.doc.content.size;
  let currentIndex = 0;
  state.doc.forEach((_child, offset) => {
    if (currentIndex === targetBlockIndex) {
      targetPos = offset;
    }
    currentIndex++;
  });

  let tr = state.tr;
  const sourceEnd = sourcePos + sourceNode.nodeSize;

  // Avoid no-op delete+insert if staying at the exact same slot (just update attrs)
  if (targetPos === sourcePos || targetPos === sourceEnd) {
    tr = tr.setNodeMarkup(sourcePos, undefined, {
      ...sourceNode.attrs,
      wrap: newWrap,
      widthPercent: newWidthPercent,
    });
    view.dispatch(tr);
    return;
  }

  if (targetPos < sourcePos) {
    tr = tr.delete(sourcePos, sourceEnd);
    tr = tr.insert(targetPos, updatedNode);
  } else {
    tr = tr.insert(targetPos, updatedNode);
    tr = tr.delete(sourcePos, sourceEnd);
  }

  // Ensure the document always has a trailing paragraph after an image so user can tap below it
  if (tr.doc.lastChild?.type.name === 'wrappableImage') {
    const paragraphType = state.schema.nodes.paragraph;
    if (paragraphType) {
      tr = tr.insert(tr.doc.content.size, paragraphType.create());
    }
  }

  view.dispatch(tr.scrollIntoView());
}

export const WrappableImage = Node.create({
  name: 'wrappableImage',
  group: 'block',
  atom: true,
  selectable: true,
  draggable: false,

  addAttributes() {
    return {
      imageId: { default: '' },
      src: { default: '' },
      wrap: { default: 'center' as WrapMode },
      widthPercent: { default: DEFAULT_CENTER_WIDTH_PERCENT },
      aspectRatio: { default: null as number | null },
    };
  },

  parseHTML() {
    return [{ tag: 'figure[data-type="wrappable-image"]' }];
  },

  renderHTML({ HTMLAttributes }) {
    return [
      'figure',
      mergeAttributes(HTMLAttributes, { 'data-type': 'wrappable-image' }),
      ['img', { src: HTMLAttributes.src }],
    ];
  },

  addCommands() {
    return {
      insertWrappableImage:
        (attrs) =>
        ({ state, dispatch }) => {
          const wrap: WrapMode = attrs.wrap ?? 'center';
          const widthPercent = clampWidthPercent(
            attrs.widthPercent ?? DEFAULT_CENTER_WIDTH_PERCENT,
            wrap
          );
          const imageType = state.schema.nodes[this.name];
          const paragraphType = state.schema.nodes.paragraph;
          if (!imageType) return false;

          const imageNode = imageType.create({
            imageId: attrs.imageId,
            src: attrs.src,
            wrap,
            widthPercent,
            aspectRatio: attrs.aspectRatio ?? null,
          });

          if (!dispatch) return true;

          const { $from } = state.selection;
          let insertPos = state.doc.content.size;
          if ($from.depth >= 1) {
            const topBlock = $from.node(1);
            // If current block is an empty paragraph, insert right before it so text stays cleanly below
            insertPos = topBlock.textContent.length === 0 ? $from.before(1) : $from.after(1);
          }

          let tr = state.tr.insert(insertPos, imageNode);
          if (paragraphType && tr.doc.lastChild?.type.name === this.name) {
            tr = tr.insert(tr.doc.content.size, paragraphType.create());
          }
          dispatch(tr.scrollIntoView());
          return true;
        },
    };
  },

  addNodeView() {
    return ({ node: initialNode, editor, getPos }) => {
      let currentNode: ProseMirrorNode = initialNode;

      const wrapper = document.createElement('figure');
      wrapper.className = 'wrappable-image-node';
      wrapper.contentEditable = 'false';

      const frame = document.createElement('div');
      frame.className = 'wrappable-image-frame';

      const img = document.createElement('img');
      img.className = 'wrappable-image-img';
      img.alt = 'Inserted note image';
      img.draggable = false;

      // Minimal delete button shown when selected (double-tap image for fullscreen preview)
      const actions = document.createElement('div');
      actions.className = 'wrappable-image-actions';

      const deleteBtn = document.createElement('button');
      deleteBtn.type = 'button';
      deleteBtn.className = 'wrappable-image-btn wrappable-image-btn--danger';
      deleteBtn.setAttribute('aria-label', 'Delete image');
      deleteBtn.innerHTML = CLOSE_SVG;

      actions.append(deleteBtn);
      frame.append(img, actions);

      // Four aspect-locked corner resize handles
      const corners: Array<'nw' | 'ne' | 'sw' | 'se'> = ['nw', 'ne', 'sw', 'se'];
      const handleEls: HTMLElement[] = [];
      for (const corner of corners) {
        const handle = document.createElement('div');
        handle.className = `resize-handle resize-handle--${corner}`;
        handle.dataset.corner = corner;
        handle.setAttribute('role', 'slider');
        handle.setAttribute('aria-label', `Resize image from ${corner} corner`);
        handleEls.push(handle);
      }

      wrapper.append(frame, ...handleEls);

      const syncDomFromNode = (n: ProseMirrorNode) => {
        const wrap = (n.attrs.wrap as WrapMode) || 'center';
        const widthPercent = clampWidthPercent(
          Number(n.attrs.widthPercent) || DEFAULT_CENTER_WIDTH_PERCENT,
          wrap
        );
        wrapper.dataset.wrap = wrap;
        wrapper.dataset.imageId = String(n.attrs.imageId ?? '');
        wrapper.style.width = `${widthPercent}%`;
        if (img.src !== n.attrs.src) {
          img.src = String(n.attrs.src ?? '');
        }
        if (n.attrs.aspectRatio && Number(n.attrs.aspectRatio) > 0) {
          img.style.aspectRatio = String(n.attrs.aspectRatio);
        }
      };

      syncDomFromNode(currentNode);

      // Update stored aspectRatio once natural dimensions load if not already provided
      img.addEventListener('load', () => {
        if (!currentNode.attrs.aspectRatio && img.naturalWidth > 0 && img.naturalHeight > 0) {
          const ratio = Number((img.naturalWidth / img.naturalHeight).toFixed(4));
          const pos = typeof getPos === 'function' ? getPos() : null;
          if (typeof pos === 'number') {
            editor.view.dispatch(
              editor.state.tr.setNodeMarkup(pos, undefined, {
                ...currentNode.attrs,
                aspectRatio: ratio,
              })
            );
          }
        }
      });

      const selectThisNode = () => {
        const pos = typeof getPos === 'function' ? getPos() : null;
        if (typeof pos === 'number') {
          editor.commands.setNodeSelection(pos);
        }
      };

      const deselectThisNode = () => {
        const pos = typeof getPos === 'function' ? getPos() : null;
        if (typeof pos === 'number') {
          const afterPos = Math.min(pos + currentNode.nodeSize, editor.state.doc.content.size);
          editor.commands.setTextSelection(afterPos);
        }
        wrapper.classList.remove('is-selected');
      };

      // Track recent touch timestamp to ignore synthetic mouse events fired after touch on Android WebView
      let lastTouchTime = 0;
      const isSyntheticMouse = () => Date.now() - lastTouchTime < 700;

      // Delete button (direct touch + click, completely isolated from frame and ProseMirror)
      let isDeleted = false;
      const handleDelete = (e: Event) => {
        e.preventDefault();
        e.stopPropagation();
        if (isDeleted) return;
        const pos = typeof getPos === 'function' ? getPos() : null;
        const imageId = String(currentNode.attrs.imageId ?? '');
        if (typeof pos === 'number') {
          isDeleted = true;
          editor.view.dispatch(editor.state.tr.delete(pos, pos + currentNode.nodeSize));
          postImageDeleted(imageId);
          announceToScreenReader('Image deleted');
        }
      };

      deleteBtn.addEventListener('touchstart', (e) => {
        lastTouchTime = Date.now();
        e.stopPropagation();
      }, { passive: true });
      deleteBtn.addEventListener('touchend', (e) => {
        lastTouchTime = Date.now();
        handleDelete(e);
      });
      deleteBtn.addEventListener('mousedown', (e) => {
        if (isSyntheticMouse()) return;
        e.stopPropagation();
      });
      deleteBtn.addEventListener('click', handleDelete);

      // ================================================================
      // 1. Aspect-locked Corner Resize (direct Touch + Mouse)
      // ================================================================
      const startCornerResize = (
        corner: 'nw' | 'ne' | 'sw' | 'se',
        startX: number,
        isTouch: boolean,
        touchId: number | null
      ) => {
        const editorEl = editor.view.dom as HTMLElement;
        const editorWidth = Math.max(editorEl.clientWidth, 1);
        const startWidthPx = wrapper.getBoundingClientRect().width;
        const wrap = (currentNode.attrs.wrap as WrapMode) || 'center';
        let latestWidthPercent = clampWidthPercent((startWidthPx / editorWidth) * 100, wrap);
        let hasMoved = false;

        const isLeftHandle = corner === 'nw' || corner === 'sw';
        const centerMultiplier = wrap === 'center' ? 2 : 1;

        const applyMove = (clientX: number) => {
          hasMoved = true;
          const rawDeltaX = clientX - startX;
          const signedDelta = isLeftHandle ? -rawDeltaX : rawDeltaX;
          const nextWidthPx = startWidthPx + signedDelta * centerMultiplier;
          latestWidthPercent = clampWidthPercent((nextWidthPx / editorWidth) * 100, wrap);
          wrapper.style.width = `${latestWidthPercent}%`;
        };

        const commitResize = () => {
          if (isTouch) {
            document.removeEventListener('touchmove', onTouchMove);
            document.removeEventListener('touchend', onTouchEnd);
            document.removeEventListener('touchcancel', onTouchEnd);
          } else {
            document.removeEventListener('mousemove', onMouseMove);
            document.removeEventListener('mouseup', onMouseUp);
          }
          if (!hasMoved) return;
          const pos = typeof getPos === 'function' ? getPos() : null;
          if (typeof pos === 'number') {
            editor.view.dispatch(
              editor.state.tr.setNodeMarkup(pos, undefined, {
                ...currentNode.attrs,
                widthPercent: latestWidthPercent,
              })
            );
            announceToScreenReader(`Image resized to ${latestWidthPercent} percent width`);
          }
        };

        const findTouch = (list: TouchList): Touch | null => {
          for (let i = 0; i < list.length; i++) {
            if (list[i].identifier === touchId) return list[i];
          }
          return null;
        };

        const onTouchMove = (e: TouchEvent) => {
          const t = findTouch(e.touches) ?? findTouch(e.changedTouches);
          if (!t) return;
          e.preventDefault();
          applyMove(t.clientX);
        };

        const onTouchEnd = (e: TouchEvent) => {
          if (touchId !== null && !findTouch(e.changedTouches)) return;
          lastTouchTime = Date.now();
          commitResize();
        };

        const onMouseMove = (e: MouseEvent) => {
          e.preventDefault();
          applyMove(e.clientX);
        };

        const onMouseUp = () => {
          commitResize();
        };

        if (isTouch) {
          document.addEventListener('touchmove', onTouchMove, { passive: false });
          document.addEventListener('touchend', onTouchEnd);
          document.addEventListener('touchcancel', onTouchEnd);
        } else {
          document.addEventListener('mousemove', onMouseMove);
          document.addEventListener('mouseup', onMouseUp);
        }
      };

      for (const handle of handleEls) {
        const corner = handle.dataset.corner as 'nw' | 'ne' | 'sw' | 'se';

        handle.addEventListener('touchstart', (e) => {
          if (e.touches.length !== 1) return;
          lastTouchTime = Date.now();
          e.preventDefault();
          e.stopPropagation();
          const t = e.touches[0];
          startCornerResize(corner, t.clientX, true, t.identifier);
        }, { passive: false });

        handle.addEventListener('mousedown', (e) => {
          if (isSyntheticMouse() || e.button !== 0) return;
          e.preventDefault();
          e.stopPropagation();
          startCornerResize(corner, e.clientX, false, null);
        });
      }

      // ================================================================
      // 2. Single-Tap Toggle, Hold-Without-Drag Preview (380ms) & Drag-to-Snap
      //    Built directly on touchstart/touchmove/touchend (+ mouse fallback)
      // ================================================================
      const TAP_SLOP_PX = 20;
      const HOLD_MOVE_SLOP_PX = 12;
      const SELECTED_DRAG_SLOP_PX = 8;
      const HORIZONTAL_DRAG_SLOP_PX = 12;
      const HOLD_PREVIEW_MS = 380;

      let holdPreviewTimer: number | null = null;
      let lastPreviewAt = 0;

      const triggerFullscreenPreview = () => {
        const now = Date.now();
        if (now - lastPreviewAt < 500) return;
        lastPreviewAt = now;
        postImagePreview(
          String(currentNode.attrs.imageId ?? ''),
          String(currentNode.attrs.src ?? '')
        );
      };

      frame.addEventListener('contextmenu', (e) => {
        e.preventDefault();
        e.stopPropagation();
      });

      const startFrameInteraction = (
        startX: number,
        startY: number,
        isTouch: boolean,
        touchId: number | null
      ) => {
        const alreadySelected = wrapper.classList.contains('is-selected');
        const startRect = frame.getBoundingClientRect();
        const offsetX = startX - startRect.left;
        const offsetY = startY - startRect.top;

        let isDragging = false;
        let holdPreviewTriggered = false;
        let currentSnapWrap: WrapMode = (currentNode.attrs.wrap as WrapMode) || 'center';
        let currentTargetBlockIndex = 0;

        const dropGuide = document.getElementById('drop-guide');
        const dropGuideLabel = document.getElementById('drop-guide-label');
        const dragGhost = document.getElementById('drag-ghost');
        const editorEl = editor.view.dom as HTMLElement;

        const clearHoldTimer = () => {
          if (holdPreviewTimer !== null) {
            window.clearTimeout(holdPreviewTimer);
            holdPreviewTimer = null;
          }
          wrapper.classList.remove('is-holding');
        };

        const beginDrag = (clientX: number, clientY: number) => {
          if (isDragging || holdPreviewTriggered) return;
          isDragging = true;
          clearHoldTimer();
          // Do NOT dispatch a ProseMirror selection transaction mid-drag —
          // Android WebView can cancel the active touch gesture when selection/focus changes.
          wrapper.classList.add('is-dragging');

          if (dragGhost) {
            dragGhost.innerHTML = '';
            const ghostImg = document.createElement('img');
            ghostImg.src = String(currentNode.attrs.src ?? '');
            dragGhost.style.width = `${Math.min(startRect.width, 160)}px`;
            dragGhost.style.height = `${Math.min(startRect.height, 160)}px`;
            dragGhost.appendChild(ghostImg);
            dragGhost.hidden = false;
            dragGhost.style.transform = `translate3d(${clientX - Math.min(offsetX, 80)}px, ${clientY - Math.min(offsetY, 80)}px, 0)`;
          }
          updateDropPreview(clientX, clientY);
        };

        const updateDropPreview = (clientX: number, clientY: number) => {
          const pos = typeof getPos === 'function' ? getPos() : -1;
          const editorRect = editorEl.getBoundingClientRect();
          currentSnapWrap = resolveSnapWrapZone(clientX, editorRect.left, editorRect.width);
          const { blocks } = getTopLevelBlockRects(editor, pos);
          currentTargetBlockIndex = findTargetBlockIndex(clientY, blocks);

          if (dragGhost) {
            const ghostW = dragGhost.offsetWidth || 120;
            const ghostH = dragGhost.offsetHeight || 90;
            dragGhost.style.transform = `translate3d(${clientX - ghostW / 2}px, ${clientY - ghostH / 2}px, 0)`;
          }

          if (dropGuide && dropGuideLabel) {
            const targetBlock = blocks.find((b) => b.index === currentTargetBlockIndex);
            const lastBlock = blocks[blocks.length - 1];
            const guideTop = targetBlock
              ? targetBlock.top
              : lastBlock
                ? lastBlock.bottom + 8
                : editorRect.top + 8;

            const guideHeight = 68;
            let guideLeft = editorRect.left;
            let guideWidth = editorRect.width;

            if (currentSnapWrap === 'left') {
              guideWidth = editorRect.width * 0.46;
              guideLeft = editorRect.left;
            } else if (currentSnapWrap === 'right') {
              guideWidth = editorRect.width * 0.46;
              guideLeft = editorRect.right - guideWidth;
            } else {
              guideWidth = editorRect.width * 0.85;
              guideLeft = editorRect.left + (editorRect.width - guideWidth) / 2;
            }

            dropGuide.style.left = `${guideLeft}px`;
            dropGuide.style.top = `${Math.max(56, Math.min(window.innerHeight - 120, guideTop))}px`;
            dropGuide.style.width = `${guideWidth}px`;
            dropGuide.style.height = `${guideHeight}px`;
            dropGuideLabel.textContent = wrapModeLabel(currentSnapWrap);
            dropGuide.hidden = false;
          }
        };

        const cleanup = () => {
          clearHoldTimer();
          if (isTouch) {
            document.removeEventListener('touchmove', onTouchMove);
            document.removeEventListener('touchend', onTouchEnd);
            document.removeEventListener('touchcancel', onTouchCancel);
          } else {
            document.removeEventListener('mousemove', onMouseMove);
            document.removeEventListener('mouseup', onMouseUp);
          }
          wrapper.classList.remove('is-dragging');
          if (dropGuide) dropGuide.hidden = true;
          if (dragGhost) dragGhost.hidden = true;
        };

        // Hold still without dragging for 380ms -> open fullscreen image preview
        clearHoldTimer();
        wrapper.classList.add('is-holding');
        holdPreviewTimer = window.setTimeout(() => {
          holdPreviewTimer = null;
          if (!isDragging) {
            holdPreviewTriggered = true;
            cleanup();
            triggerFullscreenPreview();
          }
        }, HOLD_PREVIEW_MS);

        const handleMove = (clientX: number, clientY: number, event: Event) => {
          const dx = clientX - startX;
          const dy = clientY - startY;
          const absDx = Math.abs(dx);
          const absDy = Math.abs(dy);
          const dist = Math.hypot(dx, dy);

          // On a selected image, immediately prevent native scroll on the very first move
          // so Android WebView cannot steal the gesture and emit touchcancel before drag begins.
          if (alreadySelected && event.cancelable) {
            event.preventDefault();
          }

          if (dist > HOLD_MOVE_SLOP_PX) {
            clearHoldTimer();
          }

          if (!isDragging) {
            if (alreadySelected && dist > SELECTED_DRAG_SLOP_PX) {
              beginDrag(clientX, clientY);
            } else if (!alreadySelected && absDx > HORIZONTAL_DRAG_SLOP_PX && absDx > absDy * 1.25) {
              // Horizontal swipe on an unselected image starts drag-to-wrap directly
              if (event.cancelable) event.preventDefault();
              beginDrag(clientX, clientY);
            } else if (!alreadySelected && absDy > TAP_SLOP_PX && absDy >= absDx) {
              // Vertical swipe on an unselected image lets the note scroll normally
              cleanup();
              return;
            }
          }

          if (isDragging) {
            if (event.cancelable) event.preventDefault();
            updateDropPreview(clientX, clientY);
          }
        };

        const handleEnd = (clientX: number, clientY: number) => {
          const movedDist = Math.hypot(clientX - startX, clientY - startY);
          const wasDragging = isDragging;
          const didTriggerPreview = holdPreviewTriggered;
          cleanup();

          if (didTriggerPreview) return;

          if (wasDragging) {
            const pos = typeof getPos === 'function' ? getPos() : null;
            if (typeof pos === 'number') {
              const prevWrap = (currentNode.attrs.wrap as WrapMode) || 'center';
              const prevWidth = Number(currentNode.attrs.widthPercent) || DEFAULT_CENTER_WIDTH_PERCENT;
              const nextWidth = adjustWidthForWrapChange(prevWidth, prevWrap, currentSnapWrap);
              moveImageNodeToTopLevelIndex(
                editor,
                pos,
                currentTargetBlockIndex,
                currentSnapWrap,
                nextWidth
              );
              announceToScreenReader(`Image moved to ${wrapModeLabel(currentSnapWrap)}`);
            }
          } else if (movedDist <= TAP_SLOP_PX) {
            if (!alreadySelected) {
              selectThisNode();
            } else {
              deselectThisNode();
            }
          }
        };

        const findTouch = (list: TouchList): Touch | null => {
          for (let i = 0; i < list.length; i++) {
            if (list[i].identifier === touchId) return list[i];
          }
          return null;
        };

        const onTouchMove = (e: TouchEvent) => {
          const t = findTouch(e.touches) ?? findTouch(e.changedTouches);
          if (!t) return;
          handleMove(t.clientX, t.clientY, e);
        };

        const onTouchEnd = (e: TouchEvent) => {
          const t = findTouch(e.changedTouches);
          if (!t) return;
          lastTouchTime = Date.now();
          handleEnd(t.clientX, t.clientY);
        };

        const onTouchCancel = (e: TouchEvent) => {
          if (touchId !== null && !findTouch(e.changedTouches)) return;
          lastTouchTime = Date.now();
          cleanup();
        };

        const onMouseMove = (e: MouseEvent) => {
          handleMove(e.clientX, e.clientY, e);
        };

        const onMouseUp = (e: MouseEvent) => {
          handleEnd(e.clientX, e.clientY);
        };

        if (isTouch) {
          document.addEventListener('touchmove', onTouchMove, { passive: false });
          document.addEventListener('touchend', onTouchEnd);
          document.addEventListener('touchcancel', onTouchCancel);
        } else {
          document.addEventListener('mousemove', onMouseMove);
          document.addEventListener('mouseup', onMouseUp);
        }
      };

      frame.addEventListener('touchstart', (e) => {
        if (e.touches.length !== 1) return;
        const target = e.target as HTMLElement | null;
        if (target?.closest('button, .resize-handle')) return;
        lastTouchTime = Date.now();
        // When selected, claim the touch stream immediately so Android WebView never starts scrolling
        if (wrapper.classList.contains('is-selected')) {
          e.preventDefault();
        }
        const t = e.touches[0];
        startFrameInteraction(t.clientX, t.clientY, true, t.identifier);
      }, { passive: false });

      frame.addEventListener('mousedown', (e) => {
        if (isSyntheticMouse() || e.button !== 0) return;
        const target = e.target as HTMLElement | null;
        if (target?.closest('button, .resize-handle')) return;
        startFrameInteraction(e.clientX, e.clientY, false, null);
      });

      return {
        dom: wrapper,
        update(updatedNode) {
          if (updatedNode.type.name !== 'wrappableImage') return false;
          currentNode = updatedNode;
          syncDomFromNode(updatedNode);
          return true;
        },
        selectNode() {
          wrapper.classList.add('is-selected');
        },
        deselectNode() {
          wrapper.classList.remove('is-selected');
        },
        ignoreMutation() {
          return true;
        },
        stopEvent(event) {
          const t = event.type;
          return (
            t.startsWith('pointer') ||
            t.startsWith('touch') ||
            t.startsWith('mouse') ||
            t === 'click' ||
            t === 'dblclick' ||
            t === 'contextmenu'
          );
        },
        destroy() {
          if (holdPreviewTimer !== null) {
            window.clearTimeout(holdPreviewTimer);
          }
        },
      };
    };
  },
});
