import { Node, mergeAttributes } from '@tiptap/core';
import type { Editor } from '@tiptap/core';
import type { Node as ProseMirrorNode } from '@tiptap/pm/model';
import { NodeSelection } from '@tiptap/pm/state';
import {
  announceToScreenReader,
  postDismissKeyboard,
  postImageDeleted,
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
  newWidthPercent: number,
  preserveNodeSelection = false
): boolean {
  const { state, view } = editor;
  const sourceNode = state.doc.nodeAt(sourcePos);
  if (!sourceNode || sourceNode.type.name !== 'wrappableImage') return false;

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
    if (preserveNodeSelection) {
      tr = tr.setSelection(NodeSelection.create(tr.doc, sourcePos));
    }
    view.dispatch(tr);
    return true;
  }

  let nextImagePos: number;
  if (targetPos < sourcePos) {
    tr = tr.delete(sourcePos, sourceEnd);
    tr = tr.insert(targetPos, updatedNode);
    nextImagePos = targetPos;
  } else {
    tr = tr.insert(targetPos, updatedNode);
    tr = tr.delete(sourcePos, sourceEnd);
    nextImagePos = targetPos - sourceNode.nodeSize;
  }

  // Ensure the document always has a trailing paragraph after an image so user can tap below it
  if (tr.doc.lastChild?.type.name === 'wrappableImage') {
    const paragraphType = state.schema.nodes.paragraph;
    if (paragraphType) {
      tr = tr.insert(tr.doc.content.size, paragraphType.create());
    }
  }

  if (preserveNodeSelection) {
    tr = tr.setSelection(NodeSelection.create(tr.doc, nextImagePos));
  }

  view.dispatch(tr.scrollIntoView());
  return true;
}

/**
 * Moves the currently selected wrappableImage 1 top-level block up (-1) or down (+1),
 * preserving NodeSelection on the moved image.
 */
export function moveSelectedImageByDelta(editor: Editor, delta: -1 | 1): boolean {
  const { selection, doc } = editor.state;
  if (!(selection instanceof NodeSelection) || selection.node.type.name !== 'wrappableImage') {
    return false;
  }

  const sourcePos = selection.from;
  let currentIndex = -1;
  let totalBlocks = 0;
  doc.forEach((_child, offset) => {
    if (offset === sourcePos) {
      currentIndex = totalBlocks;
    }
    totalBlocks++;
  });

  if (currentIndex < 0) return false;
  if (delta === -1 && currentIndex === 0) return false;
  if (delta === 1 && currentIndex >= totalBlocks - 1) return false;

  const targetBlockIndex = delta === -1 ? currentIndex - 1 : currentIndex + 2;
  const wrap = (selection.node.attrs.wrap as WrapMode) || 'center';
  const widthPercent = clampWidthPercent(
    Number(selection.node.attrs.widthPercent) || DEFAULT_CENTER_WIDTH_PERCENT,
    wrap
  );

  return moveImageNodeToTopLevelIndex(editor, sourcePos, targetBlockIndex, wrap, widthPercent, true);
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
      wrapper.setAttribute('inputmode', 'none');

      const frame = document.createElement('div');
      frame.className = 'wrappable-image-frame';
      frame.setAttribute('inputmode', 'none');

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

      const suppressEditorKeyboard = () => {
        const editorEl = editor.view.dom as HTMLElement;
        editorEl.setAttribute('inputmode', 'none');
        if (document.activeElement === editorEl) {
          editorEl.blur();
        }
        window.getSelection()?.removeAllRanges();
        postDismissKeyboard();
      };

      const selectThisNode = () => {
        const editorEl = editor.view.dom as HTMLElement;
        editorEl.setAttribute('inputmode', 'none');
        const pos = typeof getPos === 'function' ? getPos() : null;
        if (typeof pos === 'number') {
          editor.commands.setNodeSelection(pos);
        }
        suppressEditorKeyboard();
      };

      const deselectThisNode = () => {
        const editorEl = editor.view.dom as HTMLElement;
        editorEl.setAttribute('inputmode', 'none');
        const pos = typeof getPos === 'function' ? getPos() : null;
        if (typeof pos === 'number') {
          const afterPos = Math.min(pos + currentNode.nodeSize, editor.state.doc.content.size);
          editor.commands.setTextSelection(afterPos);
        }
        wrapper.classList.remove('is-selected');
        suppressEditorKeyboard();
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
          suppressEditorKeyboard();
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
            suppressEditorKeyboard();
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
          if (e.cancelable) e.preventDefault();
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
          document.addEventListener('touchend', onTouchEnd, { passive: false });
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
          if (isSyntheticMouse()) {
            e.preventDefault();
            return;
          }
          if (e.button !== 0) return;
          e.preventDefault();
          e.stopPropagation();
          startCornerResize(corner, e.clientX, false, null);
        });
      }

      // ================================================================
      // 2. Single-Tap Select, Hold-to-Drag (280ms) & Drag-to-Snap
      //    Built directly on touchstart/touchmove/touchend (+ mouse fallback)
      //    Fullscreen preview is triggered via the native TopAppBar button.
      // ================================================================
      const TAP_SLOP_PX = 14;
      const HOLD_MOVE_SLOP_PX = 12;
      const SELECTED_DRAG_SLOP_PX = 8;
      const HORIZONTAL_DRAG_SLOP_PX = 12;
      const HOLD_DRAG_MS = 280;
      const EDGE_SCROLL_ZONE_PX = 64;
      const MAX_EDGE_SCROLL_SPEED = 14;

      let longPressTimer: number | null = null;
      let autoScrollRaf: number | null = null;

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
        let hasMovedAfterPickup = false;
        let pickupX = startX;
        let pickupY = startY;
        let lastClientX = startX;
        let lastClientY = startY;
        let currentSnapWrap: WrapMode = (currentNode.attrs.wrap as WrapMode) || 'center';
        let currentTargetBlockIndex = 0;

        const dropGuide = document.getElementById('drop-guide');
        const dropGuideLabel = document.getElementById('drop-guide-label');
        const dragGhost = document.getElementById('drag-ghost');
        const editorEl = editor.view.dom as HTMLElement;

        const clearHoldTimer = () => {
          if (longPressTimer !== null) {
            window.clearTimeout(longPressTimer);
            longPressTimer = null;
          }
          wrapper.classList.remove('is-holding');
        };

        const stopAutoScroll = () => {
          if (autoScrollRaf !== null) {
            window.cancelAnimationFrame(autoScrollRaf);
            autoScrollRaf = null;
          }
        };

        const tickAutoScroll = () => {
          if (!isDragging) {
            autoScrollRaf = null;
            return;
          }
          const vh = window.innerHeight;
          let deltaY = 0;
          if (lastClientY < EDGE_SCROLL_ZONE_PX) {
            const ratio = Math.min(1, (EDGE_SCROLL_ZONE_PX - lastClientY) / EDGE_SCROLL_ZONE_PX);
            deltaY = -Math.ceil(ratio * MAX_EDGE_SCROLL_SPEED);
          } else if (lastClientY > vh - EDGE_SCROLL_ZONE_PX) {
            const ratio = Math.min(1, (lastClientY - (vh - EDGE_SCROLL_ZONE_PX)) / EDGE_SCROLL_ZONE_PX);
            deltaY = Math.ceil(ratio * MAX_EDGE_SCROLL_SPEED);
          }
          if (deltaY !== 0) {
            const before = window.scrollY;
            window.scrollBy(0, deltaY);
            if (window.scrollY !== before) {
              hasMovedAfterPickup = true;
              updateDropPreview(lastClientX, lastClientY);
            }
          }
          autoScrollRaf = window.requestAnimationFrame(tickAutoScroll);
        };

        let cachedBlocks: BlockRect[] = [];
        let cachedEditorRect: DOMRect | null = null;
        let cachedScrollY = -1;
        let cachedGhostW = 120;
        let cachedGhostH = 90;

        const refreshDragLayoutCache = () => {
          const pos = typeof getPos === 'function' ? getPos() : -1;
          cachedEditorRect = editorEl.getBoundingClientRect();
          cachedBlocks = getTopLevelBlockRects(editor, pos).blocks;
          cachedScrollY = window.scrollY;
        };

        const beginDrag = (clientX: number, clientY: number, movedImmediately: boolean) => {
          if (isDragging) return;
          isDragging = true;
          pickupX = clientX;
          pickupY = clientY;
          lastClientX = clientX;
          lastClientY = clientY;
          if (movedImmediately) {
            hasMovedAfterPickup = true;
          }
          clearHoldTimer();
          // Do NOT dispatch a ProseMirror selection transaction mid-drag —
          // Android WebView can cancel the active touch gesture when selection/focus changes.
          wrapper.classList.add('is-dragging');

          if (dragGhost) {
            dragGhost.innerHTML = '';
            const ghostImg = document.createElement('img');
            ghostImg.src = String(currentNode.attrs.src ?? '');
            const ghostWidth = Math.min(startRect.width, 160);
            const ghostHeight = Math.min(startRect.height, 160);
            dragGhost.style.width = `${ghostWidth}px`;
            dragGhost.style.height = `${ghostHeight}px`;
            dragGhost.appendChild(ghostImg);
            dragGhost.hidden = false;
            cachedGhostW = ghostWidth || 120;
            cachedGhostH = ghostHeight || 90;
            dragGhost.style.transform = `translate3d(${clientX - Math.min(offsetX, 80)}px, ${clientY - Math.min(offsetY, 80)}px, 0)`;
          }
          refreshDragLayoutCache();
          updateDropPreview(clientX, clientY);
          stopAutoScroll();
          autoScrollRaf = window.requestAnimationFrame(tickAutoScroll);
        };

        const updateDropPreview = (clientX: number, clientY: number) => {
          if (!cachedEditorRect || window.scrollY !== cachedScrollY) {
            refreshDragLayoutCache();
          }
          const editorRect = cachedEditorRect!;
          const blocks = cachedBlocks;
          currentSnapWrap = resolveSnapWrapZone(clientX, editorRect.left, editorRect.width);
          currentTargetBlockIndex = findTargetBlockIndex(clientY, blocks);

          if (dragGhost) {
            dragGhost.style.transform = `translate3d(${clientX - cachedGhostW / 2}px, ${clientY - cachedGhostH / 2}px, 0)`;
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
          stopAutoScroll();
          cachedEditorRect = null;
          cachedBlocks = [];
          cachedScrollY = -1;
          document.removeEventListener('keydown', onKeyDown);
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

        const onKeyDown = (e: KeyboardEvent) => {
          if (e.key === 'Escape' && isDragging) {
            e.preventDefault();
            cleanup();
            announceToScreenReader('Image drag canceled');
          }
        };

        // Hold for 280ms on any image -> pick it up into drag mode immediately
        clearHoldTimer();
        wrapper.classList.add('is-holding');
        longPressTimer = window.setTimeout(() => {
          longPressTimer = null;
          if (!isDragging) {
            beginDrag(lastClientX, lastClientY, false);
          }
        }, HOLD_DRAG_MS);

        const handleMove = (clientX: number, clientY: number, event: Event) => {
          lastClientX = clientX;
          lastClientY = clientY;
          const dx = clientX - startX;
          const dy = clientY - startY;
          const absDx = Math.abs(dx);
          const absDy = Math.abs(dy);
          const dist = Math.hypot(dx, dy);

          // On a selected image or once drag is active, prevent native scroll immediately
          // so Android WebView cannot steal the gesture and emit touchcancel.
          if ((alreadySelected || isDragging) && event.cancelable) {
            event.preventDefault();
          }

          if (!isDragging && dist > HOLD_MOVE_SLOP_PX) {
            clearHoldTimer();
          }

          if (!isDragging) {
            if (alreadySelected && dist > SELECTED_DRAG_SLOP_PX) {
              beginDrag(clientX, clientY, true);
            } else if (!alreadySelected && absDx > HORIZONTAL_DRAG_SLOP_PX && absDx > absDy * 1.25) {
              // Horizontal swipe on an unselected image starts drag-to-wrap directly
              if (event.cancelable) event.preventDefault();
              beginDrag(clientX, clientY, true);
            } else if (!alreadySelected && absDy > TAP_SLOP_PX && absDy >= absDx) {
              // Vertical swipe on an unselected image before hold completes lets the note scroll normally
              cleanup();
              return;
            }
          }

          if (isDragging) {
            if (event.cancelable) event.preventDefault();
            if (!hasMovedAfterPickup && Math.hypot(clientX - pickupX, clientY - pickupY) > 6) {
              hasMovedAfterPickup = true;
            }
            updateDropPreview(clientX, clientY);
          }
        };

        const handleEnd = (clientX: number, clientY: number) => {
          const movedDist = Math.hypot(clientX - startX, clientY - startY);
          const wasDragging = isDragging;
          const didMove = hasMovedAfterPickup;
          cleanup();

          if (wasDragging) {
            if (didMove) {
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
                suppressEditorKeyboard();
                announceToScreenReader(`Image moved to ${wrapModeLabel(currentSnapWrap)}`);
              }
            } else if (!alreadySelected) {
              // Held in place and released without moving -> select cleanly without jumping wrap zone
              selectThisNode();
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
          const movedDist = Math.hypot(t.clientX - startX, t.clientY - startY);
          // Suppress synthetic mousedown/click/selectionchange inside contenteditable
          // so Android WebView never immediately deselects the image or pops up the keyboard.
          if (e.cancelable && (isDragging || movedDist <= TAP_SLOP_PX)) {
            e.preventDefault();
          }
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

        document.addEventListener('keydown', onKeyDown);
        if (isTouch) {
          document.addEventListener('touchmove', onTouchMove, { passive: false });
          document.addEventListener('touchend', onTouchEnd, { passive: false });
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
        if (isSyntheticMouse()) {
          e.preventDefault();
          return;
        }
        if (e.button !== 0) return;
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
          if (longPressTimer !== null) {
            window.clearTimeout(longPressTimer);
          }
          if (autoScrollRaf !== null) {
            window.cancelAnimationFrame(autoScrollRaf);
          }
        },
      };
    };
  },
});
