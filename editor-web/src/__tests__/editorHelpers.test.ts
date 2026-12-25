import { describe, expect, it } from 'vitest';
import { computeTextStats, tiptapJsonToMarkdown } from '../extensions/markdownExport';
import { sanitizeLinkUrl } from '../extensions/linkMark';

describe('sanitizeLinkUrl', () => {
  it('accepts safe http, https, and mailto URLs', () => {
    expect(sanitizeLinkUrl('https://example.com/docs?q=1')).toBe('https://example.com/docs?q=1');
    expect(sanitizeLinkUrl('http://localhost:8080/test')).toBe('http://localhost:8080/test');
    expect(sanitizeLinkUrl('mailto:hello@noteup.app')).toBe('mailto:hello@noteup.app');
  });

  it('normalizes bare domains to https', () => {
    expect(sanitizeLinkUrl('example.com/path')).toBe('https://example.com/path');
  });

  it('rejects unsafe schemes and malformed inputs', () => {
    expect(sanitizeLinkUrl('javascript:alert(1)')).toBeNull();
    expect(sanitizeLinkUrl('data:text/html,<script>alert(1)</script>')).toBeNull();
    expect(sanitizeLinkUrl('vbscript:msgbox(1)')).toBeNull();
    expect(sanitizeLinkUrl('file:///etc/passwd')).toBeNull();
    expect(sanitizeLinkUrl('')).toBeNull();
    expect(sanitizeLinkUrl('   ')).toBeNull();
    expect(sanitizeLinkUrl('not a url')).toBeNull();
  });
});

describe('computeTextStats', () => {
  it('counts words and non-newline characters accurately', () => {
    expect(computeTextStats('')).toEqual({ wordCount: 0, charCount: 0 });
    expect(computeTextStats('   \n  ')).toEqual({ wordCount: 0, charCount: 5 });
    expect(computeTextStats('Hello world')).toEqual({ wordCount: 2, charCount: 11 });
    expect(computeTextStats('First line\nSecond line')).toEqual({ wordCount: 4, charCount: 21 });
  });
});

describe('tiptapJsonToMarkdown', () => {
  it('converts headings, inline marks, lists, task lists, blockquotes, code blocks, hr, links, and images', () => {
    const doc = {
      type: 'doc',
      content: [
        {
          type: 'heading',
          attrs: { level: 1 },
          content: [{ type: 'text', text: 'Project Plan' }],
        },
        {
          type: 'paragraph',
          content: [
            { type: 'text', text: 'Bold', marks: [{ type: 'bold' }] },
            { type: 'text', text: ', ' },
            { type: 'text', text: 'italic', marks: [{ type: 'italic' }] },
            { type: 'text', text: ', ' },
            { type: 'text', text: 'strike', marks: [{ type: 'strike' }] },
            { type: 'text', text: ', ' },
            { type: 'text', text: 'under', marks: [{ type: 'underline' }] },
            { type: 'text', text: ', ' },
            { type: 'text', text: 'code', marks: [{ type: 'code' }] },
            { type: 'text', text: ', and ' },
            {
              type: 'text',
              text: 'NoteUp',
              marks: [{ type: 'link', attrs: { href: 'https://noteup.app' } }],
            },
          ],
        },
        {
          type: 'bulletList',
          content: [
            {
              type: 'listItem',
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'Item A' }] }],
            },
            {
              type: 'listItem',
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'Item B' }] }],
            },
          ],
        },
        {
          type: 'orderedList',
          attrs: { start: 1 },
          content: [
            {
              type: 'listItem',
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'First' }] }],
            },
            {
              type: 'listItem',
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'Second' }] }],
            },
          ],
        },
        {
          type: 'taskList',
          content: [
            {
              type: 'taskItem',
              attrs: { checked: true },
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'Done task' }] }],
            },
            {
              type: 'taskItem',
              attrs: { checked: false },
              content: [{ type: 'paragraph', content: [{ type: 'text', text: 'Todo task' }] }],
            },
          ],
        },
        {
          type: 'blockquote',
          content: [
            { type: 'paragraph', content: [{ type: 'text', text: 'A wise quote' }] },
          ],
        },
        {
          type: 'codeBlock',
          attrs: { language: 'ts' },
          content: [{ type: 'text', text: 'const x = 42;' }],
        },
        { type: 'horizontalRule' },
        {
          type: 'wrappableImage',
          attrs: { imageId: 'img-1', src: 'https://appassets.androidplatform.net/images/img-1.webp' },
        },
      ],
    };

    const md = tiptapJsonToMarkdown(doc);
    expect(md).toBe(
      [
        '# Project Plan',
        '',
        '**Bold**, *italic*, ~~strike~~, <u>under</u>, `code`, and [NoteUp](https://noteup.app)',
        '',
        '- Item A',
        '- Item B',
        '',
        '1. First',
        '2. Second',
        '',
        '- [x] Done task',
        '- [ ] Todo task',
        '',
        '> A wise quote',
        '',
        '```ts',
        'const x = 42;',
        '```',
        '',
        '---',
        '',
        '[Image]',
      ].join('\n')
    );
  });

  it('handles empty or invalid documents gracefully', () => {
    expect(tiptapJsonToMarkdown(null)).toBe('');
    expect(tiptapJsonToMarkdown({ type: 'doc', content: [{ type: 'paragraph' }] })).toBe('');
  });
});
