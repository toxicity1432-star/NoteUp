import { describe, expect, it } from 'vitest';
import {
  adjustWidthForWrapChange,
  clampWidthPercent,
  extractImageIdsFromDocJson,
  findTargetBlockIndex,
  resolveSnapWrapZone,
  type BlockRect,
} from '../extensions/wrapMath';

describe('wrapMath', () => {
  it('resolves left, center, and right snap zones accurately', () => {
    expect(resolveSnapWrapZone(50, 0, 300)).toBe('left');
    expect(resolveSnapWrapZone(150, 0, 300)).toBe('center');
    expect(resolveSnapWrapZone(250, 0, 300)).toBe('right');
    expect(resolveSnapWrapZone(10, 0, 0)).toBe('center');
  });

  it('clamps image widths per wrap mode', () => {
    expect(clampWidthPercent(5, 'left')).toBe(20);
    expect(clampWidthPercent(90, 'left')).toBe(72);
    expect(clampWidthPercent(95, 'right')).toBe(72);
    expect(clampWidthPercent(95, 'center')).toBe(95);
    expect(clampWidthPercent(120, 'center')).toBe(100);
  });

  it('trims wide centered images cleanly when dragged to float left/right', () => {
    expect(adjustWidthForWrapChange(85, 'center', 'left')).toBe(46);
    expect(adjustWidthForWrapChange(40, 'center', 'right')).toBe(40);
    expect(adjustWidthForWrapChange(45, 'left', 'center')).toBe(60);
  });

  it('finds target insertion block index for vertical drag coordinates', () => {
    const blocks: BlockRect[] = [
      { index: 0, top: 0, bottom: 40, height: 40 },
      { index: 1, top: 48, bottom: 108, height: 60 },
      { index: 2, top: 116, bottom: 160, height: 44 },
    ];
    expect(findTargetBlockIndex(10, blocks)).toBe(0);
    expect(findTargetBlockIndex(60, blocks)).toBe(1);
    expect(findTargetBlockIndex(130, blocks)).toBe(2);
    expect(findTargetBlockIndex(220, blocks)).toBe(3);
  });

  it('extracts all wrappableImage IDs recursively from ProseMirror doc JSON', () => {
    const doc = {
      type: 'doc',
      content: [
        { type: 'wrappableImage', attrs: { imageId: 'img-1', src: 'a.webp' } },
        { type: 'paragraph', content: [{ type: 'text', text: 'Hello' }] },
        { type: 'wrappableImage', attrs: { imageId: 'img-2', src: 'b.webp' } },
      ],
    };
    expect(extractImageIdsFromDocJson(doc)).toEqual(['img-1', 'img-2']);
  });
});
