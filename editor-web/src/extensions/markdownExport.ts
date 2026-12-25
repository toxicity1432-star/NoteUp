interface JsonMark {
  type: string;
  attrs?: Record<string, unknown>;
}

interface JsonNode {
  type?: string;
  text?: string;
  attrs?: Record<string, unknown>;
  marks?: JsonMark[];
  content?: JsonNode[];
}

function renderTextWithMarks(text: string, marks?: JsonMark[]): string {
  if (!marks || marks.length === 0) return text;

  let result = text;
  const hasCode = marks.some((m) => m.type === 'code');

  if (hasCode) {
    const escaped = result.replace(/`/g, '\\`');
    result = `\`${escaped}\``;
  }

  for (const mark of marks) {
    switch (mark.type) {
      case 'bold':
        result = `**${result}**`;
        break;
      case 'italic':
        result = `*${result}*`;
        break;
      case 'strike':
        result = `~~${result}~~`;
        break;
      case 'underline':
        result = `<u>${result}</u>`;
        break;
      case 'link': {
        const href = typeof mark.attrs?.href === 'string' ? mark.attrs.href : '';
        if (href) {
          result = `[${result}](${href})`;
        }
        break;
      }
      default:
        break;
    }
  }

  return result;
}

function renderInline(nodes?: JsonNode[]): string {
  if (!Array.isArray(nodes)) return '';
  let out = '';
  for (const node of nodes) {
    if (node.type === 'text') {
      out += renderTextWithMarks(node.text ?? '', node.marks);
    } else if (node.type === 'hardBreak') {
      out += '\n';
    } else if (node.content) {
      out += renderInline(node.content);
    }
  }
  return out;
}

function renderList(
  node: JsonNode,
  kind: 'bullet' | 'ordered' | 'task',
  indentLevel: number
): string {
  const items = Array.isArray(node.content) ? node.content : [];
  const startNum = typeof node.attrs?.start === 'number' ? node.attrs.start : 1;
  const indent = '  '.repeat(indentLevel);
  const lines: string[] = [];

  items.forEach((item, idx) => {
    let prefix: string;
    if (kind === 'ordered') {
      prefix = `${startNum + idx}. `;
    } else if (kind === 'task') {
      const checked = Boolean(item.attrs?.checked);
      prefix = checked ? '- [x] ' : '- [ ] ';
    } else {
      prefix = '- ';
    }

    const children = Array.isArray(item.content) ? item.content : [];
    const itemLines: string[] = [];

    children.forEach((child, childIdx) => {
      if (child.type === 'bulletList') {
        itemLines.push(renderList(child, 'bullet', indentLevel + 1));
      } else if (child.type === 'orderedList') {
        itemLines.push(renderList(child, 'ordered', indentLevel + 1));
      } else if (child.type === 'taskList') {
        itemLines.push(renderList(child, 'task', indentLevel + 1));
      } else {
        const rendered = renderBlock(child, indentLevel);
        if (childIdx === 0) {
          itemLines.push(`${indent}${prefix}${rendered}`);
        } else if (rendered.length > 0) {
          itemLines.push(`${indent}  ${rendered}`);
        }
      }
    });

    if (itemLines.length === 0) {
      lines.push(`${indent}${prefix}`.trimEnd());
    } else {
      lines.push(itemLines.join('\n'));
    }
  });

  return lines.join('\n');
}

function renderBlock(node: JsonNode, indentLevel = 0): string {
  switch (node.type) {
    case 'paragraph':
      return renderInline(node.content);
    case 'heading': {
      const rawLevel = Number(node.attrs?.level ?? 1);
      const level = Math.max(1, Math.min(6, Number.isFinite(rawLevel) ? rawLevel : 1));
      return `${'#'.repeat(level)} ${renderInline(node.content)}`.trimEnd();
    }
    case 'bulletList':
      return renderList(node, 'bullet', indentLevel);
    case 'orderedList':
      return renderList(node, 'ordered', indentLevel);
    case 'taskList':
      return renderList(node, 'task', indentLevel);
    case 'blockquote': {
      const innerBlocks = Array.isArray(node.content)
        ? node.content.map((child) => renderBlock(child, 0)).filter((s) => s.length > 0)
        : [];
      const joined = innerBlocks.join('\n\n');
      if (!joined) return '>';
      return joined
        .split('\n')
        .map((line) => (line.length > 0 ? `> ${line}` : '>'))
        .join('\n');
    }
    case 'codeBlock': {
      const lang = typeof node.attrs?.language === 'string' ? node.attrs.language : '';
      const code = Array.isArray(node.content)
        ? node.content.map((c) => c.text ?? '').join('')
        : '';
      return `\`\`\`${lang}\n${code}\n\`\`\``;
    }
    case 'horizontalRule':
      return '---';
    case 'wrappableImage':
      return '[Image]';
    default:
      if (Array.isArray(node.content)) {
        return node.content.map((child) => renderBlock(child, indentLevel)).join('\n\n');
      }
      return '';
  }
}

/**
 * Converts a TipTap / ProseMirror document JSON object into clean, readable Markdown.
 */
export function tiptapJsonToMarkdown(doc: unknown): string {
  if (!doc || typeof doc !== 'object') return '';
  const root = doc as JsonNode;
  if (!Array.isArray(root.content)) return '';

  const blocks = root.content
    .map((block) => renderBlock(block, 0))
    .filter((block, idx, arr) => block.length > 0 || (idx > 0 && idx < arr.length - 1));

  return blocks.join('\n\n').trim();
}

/**
 * Computes word and character counts from plain text extracted from the editor.
 */
export function computeTextStats(plainText: string): { wordCount: number; charCount: number } {
  const trimmed = plainText.trim();
  const wordCount = trimmed.length === 0 ? 0 : trimmed.split(/\s+/).length;
  const charCount = plainText.replace(/\r?\n/g, '').length;
  return { wordCount, charCount };
}
