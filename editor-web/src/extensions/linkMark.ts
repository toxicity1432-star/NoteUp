import { Mark, mergeAttributes } from '@tiptap/core';
import { Plugin, PluginKey } from '@tiptap/pm/state';
import { postOpenExternalUrl } from '../bridge';

declare module '@tiptap/core' {
  interface Commands<ReturnType> {
    link: {
      setLink: (attributes: { href: string }) => ReturnType;
      unsetLink: () => ReturnType;
    };
  }
}

const ALLOWED_PROTOCOLS = new Set(['http:', 'https:', 'mailto:']);
const HAS_SCHEME_RE = /^[a-zA-Z][a-zA-Z0-9+.-]*:/;

/**
 * Validates and normalizes a user-supplied URL, permitting only safe
 * http:, https:, and mailto: schemes. Returns null for unsafe or invalid URLs.
 */
export function sanitizeLinkUrl(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (!trimmed || /\s/.test(trimmed)) return null;

  if (HAS_SCHEME_RE.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      if (!ALLOWED_PROTOCOLS.has(parsed.protocol)) {
        return null;
      }
      if (parsed.protocol === 'mailto:') {
        return trimmed.length > 'mailto:'.length ? trimmed : null;
      }
      return parsed.href;
    } catch {
      return null;
    }
  }

  // Bare domain convenience (e.g. "example.com" -> "https://example.com")
  if (trimmed.includes('.')) {
    try {
      const parsed = new URL(`https://${trimmed}`);
      if (parsed.hostname && parsed.hostname.includes('.')) {
        return parsed.href;
      }
    } catch {
      return null;
    }
  }

  return null;
}

const linkClickPluginKey = new PluginKey('noteupLinkClick');

/**
 * Lightweight zero-dependency TipTap Link mark extension.
 * Enforces safe http/https/mailto URLs and routes link clicks to the Android bridge
 * via postOpenExternalUrl instead of navigating inside the WebView.
 */
export const LinkMark = Mark.create({
  name: 'link',
  priority: 1000,
  keepOnSplit: false,
  inclusive: false,

  addAttributes() {
    return {
      href: {
        default: null,
        parseHTML: (element) => sanitizeLinkUrl(element.getAttribute('href')),
        renderHTML: (attributes) => {
          const safeHref = sanitizeLinkUrl(attributes.href);
          if (!safeHref) return {};
          return { href: safeHref };
        },
      },
    };
  },

  parseHTML() {
    return [
      {
        tag: 'a[href]',
        getAttrs: (node) => {
          if (!(node instanceof HTMLElement)) return false;
          const safeHref = sanitizeLinkUrl(node.getAttribute('href'));
          return safeHref ? { href: safeHref } : false;
        },
      },
    ];
  },

  renderHTML({ HTMLAttributes }) {
    const safeHref = sanitizeLinkUrl(HTMLAttributes.href);
    const attrs = safeHref
      ? mergeAttributes(HTMLAttributes, {
          href: safeHref,
          rel: 'noopener noreferrer nofollow',
          target: '_blank',
        })
      : mergeAttributes({ rel: 'noopener noreferrer nofollow' });
    return ['a', attrs, 0];
  },

  addCommands() {
    return {
      setLink:
        (attributes) =>
        ({ commands }) => {
          const safeHref = sanitizeLinkUrl(attributes.href);
          if (!safeHref) return false;
          return commands.setMark(this.name, { href: safeHref });
        },
      unsetLink:
        () =>
        ({ chain }) =>
          chain().extendMarkRange(this.name).unsetMark(this.name).run(),
    };
  },

  addProseMirrorPlugins() {
    return [
      new Plugin({
        key: linkClickPluginKey,
        props: {
          handleClick(_view, _pos, event) {
            const target = event.target instanceof Element ? event.target : null;
            const anchor = target?.closest('a[href]');
            if (!anchor) return false;
            const safeHref = sanitizeLinkUrl(anchor.getAttribute('href'));
            event.preventDefault();
            event.stopPropagation();
            if (safeHref) {
              postOpenExternalUrl(safeHref);
            }
            return true;
          },
        },
      }),
    ];
  },
});
