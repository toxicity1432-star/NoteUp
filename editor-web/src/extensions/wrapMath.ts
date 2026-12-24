import type { WrapMode } from '../bridge';

export const MIN_WRAP_WIDTH_PERCENT = 20;
export const MAX_FLOAT_WIDTH_PERCENT = 72;
export const MAX_CENTER_WIDTH_PERCENT = 100;
export const DEFAULT_FLOAT_WIDTH_PERCENT = 46;
export const DEFAULT_CENTER_WIDTH_PERCENT = 85;

/**
 * Maps a horizontal pointer coordinate inside the editor container
 * into one of three snap zones:
 * - Left third (< 33%) -> Float Left (text wraps on right)
 * - Right third (> 67%) -> Float Right (text wraps on left)
 * - Middle third (33%..67%) -> Center / Break Text
 */
export function resolveSnapWrapZone(
  pointerClientX: number,
  containerLeft: number,
  containerWidth: number
): WrapMode {
  if (containerWidth <= 0) return 'center';
  const ratio = (pointerClientX - containerLeft) / containerWidth;
  if (ratio < 0.33) return 'left';
  if (ratio > 0.67) return 'right';
  return 'center';
}

/**
 * Clamps an image's width percentage according to its wrap mode.
 * Floated images are capped so surrounding text always has comfortable reading width.
 */
export function clampWidthPercent(widthPercent: number, wrap: WrapMode): number {
  const max = wrap === 'center' ? MAX_CENTER_WIDTH_PERCENT : MAX_FLOAT_WIDTH_PERCENT;
  const rounded = Math.round(widthPercent);
  return Math.max(MIN_WRAP_WIDTH_PERCENT, Math.min(max, rounded));
}

/**
 * Computes a sensible width percentage when transitioning between wrap modes.
 * E.g. dragging an 85% centered image into a Left/Right float zone smoothly trims
 * it to ~46% so text immediately wraps beside it without squishing into a tiny column.
 */
export function adjustWidthForWrapChange(
  currentWidthPercent: number,
  fromWrap: WrapMode,
  toWrap: WrapMode
): number {
  if (fromWrap === toWrap) {
    return clampWidthPercent(currentWidthPercent, toWrap);
  }
  if (toWrap === 'left' || toWrap === 'right') {
    if (currentWidthPercent > 62) {
      return DEFAULT_FLOAT_WIDTH_PERCENT;
    }
    return clampWidthPercent(currentWidthPercent, toWrap);
  }
  // Switching to center/break-text
  return clampWidthPercent(Math.max(currentWidthPercent, 60), 'center');
}

export interface BlockRect {
  index: number;
  top: number;
  bottom: number;
  height: number;
}

/**
 * Finds the top-level document block index where a dragged image should be inserted
 * based on pointer vertical coordinate.
 * Returning `blocks.length` means append after the last block.
 */
export function findTargetBlockIndex(pointerClientY: number, blocks: BlockRect[]): number {
  if (blocks.length === 0) return 0;

  for (let i = 0; i < blocks.length; i++) {
    const block = blocks[i];
    const midpoint = block.top + block.height * 0.65;
    if (pointerClientY <= midpoint) {
      return block.index;
    }
  }
  return blocks[blocks.length - 1].index + 1;
}

export function wrapModeLabel(wrap: WrapMode): string {
  switch (wrap) {
    case 'left':
      return 'Wrap Left';
    case 'right':
      return 'Wrap Right';
    case 'center':
      return 'Break Text';
  }
}

export function extractImageIdsFromDocJson(doc: unknown): string[] {
  const ids: string[] = [];
  const walk = (node: unknown) => {
    if (!node || typeof node !== 'object') return;
    const record = node as Record<string, unknown>;
    if (record.type === 'wrappableImage' && record.attrs && typeof record.attrs === 'object') {
      const attrs = record.attrs as Record<string, unknown>;
      if (typeof attrs.imageId === 'string' && attrs.imageId.length > 0) {
        ids.push(attrs.imageId);
      }
    }
    if (Array.isArray(record.content)) {
      for (const child of record.content) {
        walk(child);
      }
    }
  };
  walk(doc);
  return ids;
}
