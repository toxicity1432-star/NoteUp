import { Extension } from '@tiptap/core';
import type { Node as ProseMirrorNode } from '@tiptap/pm/model';
import { Plugin, PluginKey, type Transaction } from '@tiptap/pm/state';
import { Decoration, DecorationSet, type EditorView } from '@tiptap/pm/view';
import { postFindResults } from '../bridge';

export interface FindMatchRange {
  from: number;
  to: number;
}

interface FindPluginState {
  query: string;
  matches: FindMatchRange[];
  activeIndex: number; // 0-based index into matches, or -1 when empty
  decorations: DecorationSet;
}

type FindAction =
  | { type: 'setQuery'; query: string }
  | { type: 'next' }
  | { type: 'prev' }
  | { type: 'clear' };

declare module '@tiptap/core' {
  interface Commands<ReturnType> {
    findHighlight: {
      setFindQuery: (query: string) => ReturnType;
      findNext: () => ReturnType;
      findPrev: () => ReturnType;
      clearFind: () => ReturnType;
    };
  }
}

export const findHighlightPluginKey = new PluginKey<FindPluginState>('noteupFindHighlight');

interface TextSegment {
  blockStart: number;
  blockEnd: number;
  docPos: number;
}

function mapBlockOffsetToDocPos(offset: number, segments: TextSegment[], isEnd: boolean): number | null {
  for (const seg of segments) {
    if (isEnd ? offset > seg.blockStart && offset <= seg.blockEnd : offset >= seg.blockStart && offset < seg.blockEnd) {
      return seg.docPos + (offset - seg.blockStart);
    }
  }
  return null;
}

/**
 * Finds all case-insensitive occurrences of `query` across textblocks in a ProseMirror doc,
 * preserving matches that span across inline marks (bold, italic, color, links, etc.).
 */
export function findMatchesInDoc(doc: ProseMirrorNode, query: string): FindMatchRange[] {
  const trimmed = query;
  if (!trimmed) return [];
  const lowerQuery = trimmed.toLowerCase();
  const matches: FindMatchRange[] = [];

  doc.descendants((node, pos) => {
    if (!node.isTextblock) return true;

    const segments: TextSegment[] = [];
    let blockText = '';
    const blockContentStart = pos + 1;

    node.descendants((child, childOffset) => {
      if (child.isText && child.text) {
        const blockStart = blockText.length;
        blockText += child.text;
        segments.push({
          blockStart,
          blockEnd: blockText.length,
          docPos: blockContentStart + childOffset,
        });
      }
      return false;
    });

    if (blockText.length === 0) return false;

    const lowerBlock = blockText.toLowerCase();
    let searchFrom = 0;
    while (searchFrom <= lowerBlock.length - lowerQuery.length) {
      const idx = lowerBlock.indexOf(lowerQuery, searchFrom);
      if (idx === -1) break;
      const from = mapBlockOffsetToDocPos(idx, segments, false);
      const to = mapBlockOffsetToDocPos(idx + lowerQuery.length, segments, true);
      if (from !== null && to !== null && to > from) {
        matches.push({ from, to });
      }
      searchFrom = idx + lowerQuery.length;
    }

    return false;
  });

  return matches;
}

function buildDecorations(doc: ProseMirrorNode, matches: FindMatchRange[], activeIndex: number): DecorationSet {
  if (matches.length === 0) return DecorationSet.empty;
  const decorations = matches.map((match, idx) =>
    Decoration.inline(match.from, match.to, {
      class: idx === activeIndex ? 'find-match find-match--active' : 'find-match',
    })
  );
  return DecorationSet.create(doc, decorations);
}

function emptyFindState(): FindPluginState {
  return {
    query: '',
    matches: [],
    activeIndex: -1,
    decorations: DecorationSet.empty,
  };
}

function scrollActiveMatchIntoView(view: EditorView): void {
  const activeEl = view.dom.querySelector('.find-match--active');
  if (activeEl instanceof HTMLElement) {
    const prefersReducedMotion =
      typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    activeEl.scrollIntoView({
      behavior: prefersReducedMotion ? 'auto' : 'smooth',
      block: 'center',
      inline: 'nearest',
    });
  }
}

function emitFindState(state: FindPluginState): void {
  const total = state.matches.length;
  const activeIndex = total > 0 && state.activeIndex >= 0 ? state.activeIndex : 0;
  postFindResults(activeIndex, total);
}

/**
 * Lightweight ProseMirror Find-in-Note decoration plugin.
 * Highlights all case-insensitive matches, tracks the active match, scrolls it into view,
 * and reports `(activeIndex, total)` back to Android via `postFindResults`.
 */
export const FindHighlight = Extension.create({
  name: 'findHighlight',

  addCommands() {
    const dispatchAction =
      (action: FindAction) =>
      ({ tr, dispatch }: { tr: Transaction; dispatch?: (tr: Transaction) => void }) => {
        tr.setMeta(findHighlightPluginKey, action);
        if (dispatch) {
          dispatch(tr);
        }
        return true;
      };

    return {
      setFindQuery: (query: string) => dispatchAction({ type: 'setQuery', query }),
      findNext: () => dispatchAction({ type: 'next' }),
      findPrev: () => dispatchAction({ type: 'prev' }),
      clearFind: () => dispatchAction({ type: 'clear' }),
    };
  },

  addProseMirrorPlugins() {
    return [
      new Plugin<FindPluginState>({
        key: findHighlightPluginKey,
        state: {
          init: () => emptyFindState(),
          apply(tr, prev, _oldState, newState): FindPluginState {
            const action = tr.getMeta(findHighlightPluginKey) as FindAction | undefined;
            if (action) {
              switch (action.type) {
                case 'clear':
                  return emptyFindState();
                case 'setQuery': {
                  const query = action.query;
                  if (!query) return emptyFindState();
                  const matches = findMatchesInDoc(newState.doc, query);
                  const activeIndex = matches.length > 0 ? 0 : -1;
                  return {
                    query,
                    matches,
                    activeIndex,
                    decorations: buildDecorations(newState.doc, matches, activeIndex),
                  };
                }
                case 'next': {
                  if (prev.matches.length === 0) return prev;
                  const activeIndex = (prev.activeIndex + 1) % prev.matches.length;
                  return {
                    ...prev,
                    activeIndex,
                    decorations: buildDecorations(newState.doc, prev.matches, activeIndex),
                  };
                }
                case 'prev': {
                  if (prev.matches.length === 0) return prev;
                  const activeIndex = (prev.activeIndex - 1 + prev.matches.length) % prev.matches.length;
                  return {
                    ...prev,
                    activeIndex,
                    decorations: buildDecorations(newState.doc, prev.matches, activeIndex),
                  };
                }
              }
            }

            if (tr.docChanged && prev.query.length > 0) {
              const matches = findMatchesInDoc(newState.doc, prev.query);
              const activeIndex =
                matches.length > 0
                  ? Math.min(Math.max(prev.activeIndex, 0), matches.length - 1)
                  : -1;
              return {
                query: prev.query,
                matches,
                activeIndex,
                decorations: buildDecorations(newState.doc, matches, activeIndex),
              };
            }

            return prev;
          },
        },
        props: {
          decorations(state) {
            return findHighlightPluginKey.getState(state)?.decorations ?? DecorationSet.empty;
          },
        },
        view() {
          return {
            update(view, prevState) {
              const prev = findHighlightPluginKey.getState(prevState);
              const next = findHighlightPluginKey.getState(view.state);
              if (!prev || !next) return;
              const changed =
                prev.query !== next.query ||
                prev.matches.length !== next.matches.length ||
                prev.activeIndex !== next.activeIndex;
              if (changed) {
                emitFindState(next);
                if (
                  next.matches.length > 0 &&
                  (prev.query !== next.query || prev.activeIndex !== next.activeIndex)
                ) {
                  scrollActiveMatchIntoView(view);
                }
              }
            },
          };
        },
      }),
    ];
  },
});
