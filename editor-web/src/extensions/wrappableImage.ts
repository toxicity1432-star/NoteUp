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

      // Delete button (isolate touch/pointer/mouse events from frame and ProseMirror)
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

      deleteBtn.addEventListener('pointerdown', (e) => {
        e.stopPropagation();
      });
      deleteBtn.addEventListener('touchstart', (e) => {
        e.stopPropagation();
      });
      deleteBtn.addEventListener('pointerup', handleDelete);
      deleteBtn.addEventListener('click', handleDelete);

      // ================================================================
      // 1. Aspect-locked Corner Resize
      // ================================================================
      for (const handle of handleEls) {
        handle.addEventListener('touchstart', (e) => {
          e.stopPropagation();
        }, { passive: true });

        handle.addEventListener('pointerdown', (startEvent) => {
          if (startEvent.button !== 0) return;
          startEvent.preventDefault();
          startEvent.stopPropagation();

          try {
            handle.setPointerCapture(startEvent.pointerId);
          } catch {
            // Pointer capture optional
          }

          const corner = handle.dataset.corner as 'nw' | 'ne' | 'sw' | 'se';
          const editorEl = editor.view.dom as HTMLElement;
          const editorWidth = Math.max(editorEl.clientWidth, 1);
          const startX = startEvent.clientX;
          const startWidthPx = wrapper.getBoundingClientRect().width;
          const wrap = (currentNode.attrs.wrap as WrapMode) || 'center';
          let latestWidthPercent = clampWidthPercent((startWidthPx / editorWidth) * 100, wrap);
          let hasMoved = false;

          const isLeftHandle = corner === 'nw' || corner === 'sw';
          const centerMultiplier = wrap === 'center' ? 2 : 1;

          const preventTouchScroll = (touchEvent: TouchEvent) => {
            touchEvent.preventDefault();
          };

          const onMove = (moveEvent: PointerEvent) => {
            if (moveEvent.pointerId !== startEvent.pointerId) return;
            moveEvent.preventDefault();
            hasMoved = true;
            const rawDeltaX = moveEvent.clientX - startX;
            const signedDelta = isLeftHandle ? -rawDeltaX : rawDeltaX;
            const nextWidthPx = startWidthPx + signedDelta * centerMultiplier;
            latestWidthPercent = clampWidthPercent((nextWidthPx / editorWidth) * 100, wrap);
            wrapper.style.width = `${latestWidthPercent}%`;
          };

          const finishResize = (endEvent: PointerEvent) => {
            if (endEvent.pointerId !== startEvent.pointerId) return;
            document.removeEventListener('pointermove', onMove);
            document.removeEventListener('pointerup', finishResize);
            document.removeEventListener('pointercancel', finishResize);
            document.removeEventListener('touchmove', preventTouchScroll);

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

          document.addEventListener('touchmove', preventTouchScroll, { passive: false });
          document.addEventListener('pointermove', onMove, { passive: false });
          document.addEventListener('pointerup', finishResize);
          document.addEventListener('pointercancel', finishResize);
        });
      }

      // ================================================================
      // 2. Single-Tap Toggle, Quick Double-Tap Preview & Drag-to-Snap
      // ================================================================
      const TAP_SLOP_PX = 24;
      const DRAG_SLOP_PX = 18;
      const DOUBLE_TAP_GAP_MS = 450;
      const DOUBLE_TAP_MAX_DIST_PX = 96;
      const LONG_PRESS_MS = 280;

      let longPressTimer: number | null = null;
      let pendingDeselectTimer: number | null = null;
      let lastTapUpAt = 0;
      let lastTapX = 0;
      let lastTapY = 0;
      let lastPreviewAt = 0;

      const cancelPendingDeselect = () => {
        if (pendingDeselectTimer !== null) {
          window.clearTimeout(pendingDeselectTimer);
          pendingDeselectTimer = null;
        }
      };

      const triggerFullscreenPreview = () => {
        const now = Date.now();
        if (now - lastPreviewAt < 400) return;
        lastPreviewAt = now;
        cancelPendingDeselect();
        lastTapUpAt = 0;
        postImagePreview(
          String(currentNode.attrs.imageId ?? ''),
          String(currentNode.attrs.src ?? '')
        );
      };

      // Native dblclick fallback in case WebView gesture classifier emits dblclick directly
      frame.addEventListener('dblclick', (e) => {
        const target = e.target as HTMLElement | null;
        if (target?.closest('button, .resize-handle')) return;
        e.preventDefault();
        e.stopPropagation();
        triggerFullscreenPreview();
      });

      frame.addEventListener('pointerdown', (startEvent) => {
        if (startEvent.button !== 0) return;
        const target = startEvent.target as HTMLElement | null;
        if (target?.closest('button, .resize-handle')) return;

        // Cancel any pending deselect as soon as a second finger touch begins
        cancelPendingDeselect();

        const downAt = Date.now();
        const alreadySelected = wrapper.classList.contains('is-selected');
        const pointerId = startEvent.pointerId;
        const startX = startEvent.clientX;
        const startY = startEvent.clientY;
        const startRect = frame.getBoundingClientRect();
        const offsetX = startX - startRect.left;
        const offsetY = startY - startRect.top;

        // Check double-tap gap from previous tap lift to THIS tap down
        const isSecondTapCandidate =
          lastTapUpAt > 0 &&
          downAt - lastTapUpAt <= DOUBLE_TAP_GAP_MS &&
          Math.hypot(startX - lastTapX, startY - lastTapY) <= DOUBLE_TAP_MAX_DIST_PX;

        let isDragging = false;
        let currentSnapWrap: WrapMode = (currentNode.attrs.wrap as WrapMode) || 'center';
        let currentTargetBlockIndex = 0;

        const dropGuide = document.getElementById('drop-guide');
        const dropGuideLabel = document.getElementById('drop-guide-label');
        const dragGhost = document.getElementById('drag-ghost');
        const editorEl = editor.view.dom as HTMLElement;

        const preventTouchScroll = (touchEvent: TouchEvent) => {
          if (isDragging) {
            touchEvent.preventDefault();
          }
        };

        const beginDrag = (clientX: number, clientY: number) => {
          if (isDragging) return;
          isDragging = true;
          cancelPendingDeselect();
          lastTapUpAt = 0;
          selectThisNode();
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

        const clearTimers = () => {
          if (longPressTimer !== null) {
            window.clearTimeout(longPressTimer);
            longPressTimer = null;
          }
        };

        // Allow long-press on unselected image to pick it up immediately
        if (!alreadySelected && !isSecondTapCandidate) {
          longPressTimer = window.setTimeout(() => {
            beginDrag(startX, startY);
          }, LONG_PRESS_MS);
        }

        const onMove = (moveEvent: PointerEvent) => {
          if (moveEvent.pointerId !== pointerId) return;
          const dx = moveEvent.clientX - startX;
          const dy = moveEvent.clientY - startY;
          const dist = Math.hypot(dx, dy);

          if (!isDragging) {
            if (alreadySelected && dist > DRAG_SLOP_PX) {
              clearTimers();
              beginDrag(moveEvent.clientX, moveEvent.clientY);
            } else if (!alreadySelected && dist > TAP_SLOP_PX) {
              // User is scrolling the note — cancel long press and let native scroll proceed
              clearTimers();
              cleanup();
              return;
            }
          }

          if (isDragging) {
            moveEvent.preventDefault();
            updateDropPreview(moveEvent.clientX, moveEvent.clientY);
          }
        };

        const cleanup = () => {
          clearTimers();
          document.removeEventListener('touchmove', preventTouchScroll);
          document.removeEventListener('pointermove', onMove);
          document.removeEventListener('pointerup', onUp);
          document.removeEventListener('pointercancel', onCancel);
          wrapper.classList.remove('is-dragging');
          if (dropGuide) dropGuide.hidden = true;
          if (dragGhost) dragGhost.hidden = true;
        };

        const onUp = (upEvent: PointerEvent) => {
          if (upEvent.pointerId !== pointerId) return;
          const movedDist = Math.hypot(upEvent.clientX - startX, upEvent.clientY - startY);
          const wasDragging = isDragging;
          cleanup();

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
            if (isSecondTapCandidate) {
              triggerFullscreenPreview();
            } else {
              lastTapUpAt = Date.now();
              lastTapX = upEvent.clientX;
              lastTapY = upEvent.clientY;
              if (!alreadySelected) {
                selectThisNode();
              } else {
                // Wait for possible second tap before toggling selection off
                cancelPendingDeselect();
                pendingDeselectTimer = window.setTimeout(() => {
                  pendingDeselectTimer = null;
                  deselectThisNode();
                }, DOUBLE_TAP_GAP_MS);
              }
            }
          }
        };

        const onCancel = (cancelEvent: PointerEvent) => {
          if (cancelEvent.pointerId !== pointerId) return;
          cleanup();
        };

        document.addEventListener('touchmove', preventTouchScroll, { passive: false });
        document.addEventListener('pointermove', onMove, { passive: false });
        document.addEventListener('pointerup', onUp);
        document.addEventListener('pointercancel', onCancel);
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
          // Prevent ProseMirror from interrupting live DOM width/class updates during resize & drag
          return true;
        },
        stopEvent(event) {
          // Isolate all touch/pointer/mouse events inside the image so ProseMirror never steals gestures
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
          if (longPressTimer !== null) {
            window.clearTimeout(longPressTimer);
          }
          cancelPendingDeselect();
        },
      };
    };
  },
});
