import { Editor } from '@tiptap/core';
import { EditorState, NodeSelection } from '@tiptap/pm/state';
import StarterKit from '@tiptap/starter-kit';
import Underline from '@tiptap/extension-underline';
import TextStyle from '@tiptap/extension-text-style';
import Color from '@tiptap/extension-color';
import Highlight from '@tiptap/extension-highlight';
import TextAlign from '@tiptap/extension-text-align';
import TaskList from '@tiptap/extension-task-list';
import TaskItem from '@tiptap/extension-task-item';
import Placeholder from '@tiptap/extension-placeholder';
import { FontSize } from './extensions/fontSize';
import { LinkMark } from './extensions/linkMark';
import { FindHighlight } from './extensions/findHighlight';
import { computeTextStats, tiptapJsonToMarkdown } from './extensions/markdownExport';
import { moveSelectedImageByDelta, WrappableImage } from './extensions/wrappableImage';
import {
  adjustWidthForWrapChange,
  clampWidthPercent,
  DEFAULT_CENTER_WIDTH_PERCENT,
  extractImageIdsFromDocJson,
} from './extensions/wrapMath';
import {
  announceToScreenReader,
  postDismissKeyboard,
  postDocumentChanged,
  postFindResults,
  postImageDeleted,
  postImagePasted,
  postReady,
  postSelectionChangedJson,
  type DocumentUpdatePayload,
  type EditorThemeTokens,
  type NoteUpEditorApi,
  type SelectionState,
  type WrapMode,
} from './bridge';

function parseFontSizePx(raw: unknown): number {
  if (typeof raw !== 'string') return 16;
  const parsed = parseInt(raw.replace(/[^0-9]/g, ''), 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 16;
}

function parseCommandArg(argJson?: string): unknown {
  if (argJson === undefined) return undefined;
  try {
    return JSON.parse(argJson);
  } catch {
    return argJson;
  }
}

function buildDocumentPayload(editor: Editor): DocumentUpdatePayload {
  const jsonObj = editor.getJSON();
  return {
    contentJson: JSON.stringify(jsonObj),
    plainText: editor.getText({ blockSeparator: '\n' }).trim(),
    imageIds: extractImageIdsFromDocJson(jsonObj),
  };
}

const NON_KEYBOARD_COMMANDS = new Set([
  'setImageWrap',
  'setImageWidth',
  'moveImageUp',
  'moveImageDown',
  'deleteSelectedImage',
  'findQuery',
  'findNext',
  'findPrev',
  'clearFind',
]);

function formattingSignature(state: SelectionState): string {
  const { wordCount: _wordCount, charCount: _charCount, ...formatting } = state;
  return JSON.stringify(formatting);
}

export function createNoteUpEditor(mountEl: HTMLElement): NoteUpEditorApi {
  let suppressUpdateEmit = false;
  let debounceTimer: number | null = null;
  let selectionRafId: number | null = null;
  let statsDebounceTimer: number | null = null;
  let lastSelectionJson: string | null = null;
  let lastFormattingSig: string | null = null;

  // Cache word/char counts keyed by immutable ProseMirror doc reference so cursor-only moves do zero doc walks
  let cachedStatsDoc: unknown = null;
  let cachedWordCount = 0;
  let cachedCharCount = 0;

  const getDocStats = (ed: Editor): { wordCount: number; charCount: number } => {
    if (ed.state.doc !== cachedStatsDoc) {
      cachedStatsDoc = ed.state.doc;
      const stats = computeTextStats(ed.getText({ blockSeparator: '\n' }));
      cachedWordCount = stats.wordCount;
      cachedCharCount = stats.charCount;
    }
    return { wordCount: cachedWordCount, charCount: cachedCharCount };
  };

  const buildSelectionState = (ed: Editor): SelectionState => {
    const textStyleAttrs = ed.getAttributes('textStyle');
    const highlightAttrs = ed.getAttributes('highlight');

    let headingLevel = 0;
    for (const level of [1, 2, 3] as const) {
      if (ed.isActive('heading', { level })) {
        headingLevel = level;
        break;
      }
    }

    let textAlign: SelectionState['textAlign'] = 'left';
    for (const align of ['center', 'right', 'justify'] as const) {
      if (ed.isActive({ textAlign: align })) {
        textAlign = align;
        break;
      }
    }

    let selectedImageId: string | null = null;
    let selectedImageWrap: WrapMode | null = null;
    let selectedImageWidth: number | null = null;
    const sel = ed.state.selection;
    if (sel instanceof NodeSelection && sel.node.type.name === 'wrappableImage') {
      const attrs = sel.node.attrs;
      selectedImageId = String(attrs.imageId ?? '');
      const rawWrap = attrs.wrap;
      selectedImageWrap =
        rawWrap === 'left' || rawWrap === 'center' || rawWrap === 'right' ? rawWrap : 'center';
      const rawWidth = Number(attrs.widthPercent);
      selectedImageWidth = Number.isFinite(rawWidth) && rawWidth > 0 ? Math.round(rawWidth) : null;
    }

    const { wordCount, charCount } = getDocStats(ed);

    return {
      bold: ed.isActive('bold'),
      italic: ed.isActive('italic'),
      underline: ed.isActive('underline'),
      strike: ed.isActive('strike'),
      textColor: typeof textStyleAttrs.color === 'string' ? textStyleAttrs.color : null,
      highlightColor: typeof highlightAttrs.color === 'string' ? highlightAttrs.color : null,
      headingLevel,
      bulletList: ed.isActive('bulletList'),
      orderedList: ed.isActive('orderedList'),
      taskList: ed.isActive('taskList'),
      blockquote: ed.isActive('blockquote'),
      codeBlock: ed.isActive('codeBlock'),
      link: ed.isActive('link'),
      canIndent: ed.can().sinkListItem('taskItem') || ed.can().sinkListItem('listItem'),
      canOutdent: ed.can().liftListItem('taskItem') || ed.can().liftListItem('listItem'),
      textAlign,
      fontSize: parseFontSizePx(textStyleAttrs.fontSize),
      canUndo: ed.can().undo(),
      canRedo: ed.can().redo(),
      selectedImageId,
      selectedImageWrap,
      selectedImageWidth,
      wordCount,
      charCount,
    };
  };

  const emitSelectionNow = (ed: Editor) => {
    if (selectionRafId !== null) {
      window.cancelAnimationFrame(selectionRafId);
      selectionRafId = null;
    }
    if (statsDebounceTimer !== null) {
      window.clearTimeout(statsDebounceTimer);
      statsDebounceTimer = null;
    }
    const state = buildSelectionState(ed);
    const nextJson = JSON.stringify(state);
    if (nextJson !== lastSelectionJson) {
      lastSelectionJson = nextJson;
      lastFormattingSig = formattingSignature(state);
      postSelectionChangedJson(nextJson);
    }
  };

  const scheduleSelectionEmit = (ed: Editor) => {
    if (selectionRafId !== null) return;
    selectionRafId = window.requestAnimationFrame(() => {
      selectionRafId = null;
      const state = buildSelectionState(ed);
      const nextJson = JSON.stringify(state);
      if (nextJson === lastSelectionJson) return;

      const nextSig = formattingSignature(state);
      if (nextSig !== lastFormattingSig) {
        if (statsDebounceTimer !== null) {
          window.clearTimeout(statsDebounceTimer);
          statsDebounceTimer = null;
        }
        lastSelectionJson = nextJson;
        lastFormattingSig = nextSig;
        postSelectionChangedJson(nextJson);
      } else {
        // Only wordCount/charCount changed during plain typing — debounce to avoid per-keystroke IPC
        if (statsDebounceTimer !== null) {
          window.clearTimeout(statsDebounceTimer);
        }
        statsDebounceTimer = window.setTimeout(() => {
          statsDebounceTimer = null;
          emitSelectionNow(ed);
        }, 300);
      }
    });
  };

  const editor = new Editor({
    element: mountEl,
    extensions: [
      StarterKit.configure({
        heading: { levels: [1, 2, 3] },
      }),
      Underline,
      TextStyle,
      Color,
      FontSize,
      LinkMark,
      Highlight.configure({ multicolor: true }),
      TextAlign.configure({
        types: ['heading', 'paragraph'],
      }),
      TaskList,
      TaskItem.configure({
        nested: true,
      }),
      Placeholder.configure({
        placeholder: 'Start writing… tap + to insert an image',
      }),
      FindHighlight,
      WrappableImage,
    ],
    content: { type: 'doc', content: [{ type: 'paragraph' }] },
    onUpdate({ editor: ed }) {
      if (suppressUpdateEmit) return;
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
      }
      debounceTimer = window.setTimeout(() => {
        debounceTimer = null;
        postDocumentChanged(buildDocumentPayload(ed));
      }, 350);
    },
    onTransaction({ editor: ed }) {
      scheduleSelectionEmit(ed);
    },
  });

  // Synchronously suppress the Android soft keyboard when touching an image node,
  // and immediately re-enable it when touching any text area outside an image.
  const editorDom = editor.view.dom as HTMLElement;
  const suppressKeyboard = () => {
    editorDom.setAttribute('inputmode', 'none');
    if (document.activeElement === editorDom) {
      editorDom.blur();
    }
    window.getSelection()?.removeAllRanges();
    postDismissKeyboard();
  };

  const syncKeyboardModeForTarget = (target: EventTarget | null) => {
    const el = target instanceof Element ? target : null;
    if (el?.closest('.wrappable-image-node')) {
      editorDom.setAttribute('inputmode', 'none');
      if (document.activeElement === editorDom) {
        editorDom.blur();
      }
      postDismissKeyboard();
    } else {
      editorDom.removeAttribute('inputmode');
    }
  };
  editorDom.addEventListener('touchstart', (e) => syncKeyboardModeForTarget(e.target), {
    capture: true,
    passive: true,
  });
  editorDom.addEventListener('mousedown', (e) => syncKeyboardModeForTarget(e.target), {
    capture: true,
  });

  // Intercept clipboard image pastes and hand off raw base64 + mimeType to Android native storage
  editorDom.addEventListener('paste', (e: ClipboardEvent) => {
    const items = e.clipboardData?.items;
    if (!items) return;
    for (let i = 0; i < items.length; i++) {
      const item = items[i];
      if (item.kind === 'file' && item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (!file) continue;
        e.preventDefault();
        const mimeType = item.type || file.type || 'image/png';
        const reader = new FileReader();
        reader.onload = () => {
          const result = typeof reader.result === 'string' ? reader.result : '';
          const commaIdx = result.indexOf(',');
          const base64NoPrefix = commaIdx >= 0 ? result.slice(commaIdx + 1) : result;
          if (base64NoPrefix.length > 0) {
            postImagePasted(base64NoPrefix, mimeType);
          }
        };
        reader.readAsDataURL(file);
        return;
      }
    }
  });

  const resetEditorStateWithCurrentDoc = () => {
    const freshState = EditorState.create({
      doc: editor.state.doc,
      plugins: editor.state.plugins,
    });
    editor.view.updateState(freshState);
  };

  const api: NoteUpEditorApi = {
    setContent(contentJson: string) {
      suppressUpdateEmit = true;
      try {
        if (!contentJson || contentJson.trim() === '') {
          editor.commands.setContent({ type: 'doc', content: [{ type: 'paragraph' }] }, false);
        } else {
          const parsed = JSON.parse(contentJson);
          editor.commands.setContent(parsed, false);
        }
      } catch {
        editor.commands.setContent(
          {
            type: 'doc',
            content: [{ type: 'paragraph', content: [{ type: 'text', text: contentJson }] }],
          },
          false
        );
      } finally {
        resetEditorStateWithCurrentDoc();
        cachedStatsDoc = null;
        suppressUpdateEmit = false;
        emitSelectionNow(editor);
      }
    },

    applyTheme(themeJson: string) {
      try {
        const theme = JSON.parse(themeJson) as EditorThemeTokens;
        const root = document.documentElement;
        root.dataset.theme = theme.isDark ? 'dark' : 'light';
        root.style.colorScheme = theme.isDark ? 'dark' : 'light';
        root.style.backgroundColor = theme.surface;
        root.style.color = theme.onSurface;
        root.style.setProperty('--md-surface', theme.surface);
        root.style.setProperty('--md-surface-variant', theme.surfaceVariant);
        root.style.setProperty('--md-on-surface', theme.onSurface);
        root.style.setProperty('--md-on-surface-variant', theme.onSurfaceVariant);
        root.style.setProperty('--md-primary', theme.primary);
        root.style.setProperty('--md-on-primary', theme.onPrimary);
        root.style.setProperty('--md-primary-container', theme.primaryContainer);
        root.style.setProperty('--md-on-primary-container', theme.onPrimaryContainer);
        root.style.setProperty('--md-outline', theme.outline);
        root.style.setProperty('--md-error', theme.error);
        root.style.setProperty('--md-on-error', theme.onError);
      } catch {
        // Ignore malformed theme payload
      }
    },

    insertImage(imageId: string, src: string, aspectRatio: number | null) {
      editor.commands.insertWrappableImage({
        imageId,
        src,
        aspectRatio,
      });
      postDocumentChanged(buildDocumentPayload(editor));
      emitSelectionNow(editor);
    },

    execCommand(command: string, argJson?: string) {
      if (!NON_KEYBOARD_COMMANDS.has(command)) {
        editorDom.removeAttribute('inputmode');
      }
      const arg = parseCommandArg(argJson);
      switch (command) {
        case 'bold':
          editor.chain().focus().toggleBold().run();
          break;
        case 'italic':
          editor.chain().focus().toggleItalic().run();
          break;
        case 'underline':
          editor.chain().focus().toggleUnderline().run();
          break;
        case 'strike':
          editor.chain().focus().toggleStrike().run();
          break;
        case 'textColor':
          if (!arg) {
            editor.chain().focus().unsetColor().run();
          } else {
            editor.chain().focus().setColor(String(arg)).run();
          }
          break;
        case 'highlight':
          if (!arg) {
            editor.chain().focus().unsetHighlight().run();
          } else {
            editor.chain().focus().setHighlight({ color: String(arg) }).run();
          }
          break;
        case 'heading': {
          const level = Number(arg);
          if (level >= 1 && level <= 3) {
            editor.chain().focus().toggleHeading({ level: level as 1 | 2 | 3 }).run();
          } else {
            editor.chain().focus().setParagraph().run();
          }
          break;
        }
        case 'bulletList':
          editor.chain().focus().toggleBulletList().run();
          break;
        case 'orderedList':
          editor.chain().focus().toggleOrderedList().run();
          break;
        case 'taskList':
          editor.chain().focus().toggleTaskList().run();
          break;
        case 'blockquote':
          editor.chain().focus().toggleBlockquote().run();
          break;
        case 'codeBlock':
          editor.chain().focus().toggleCodeBlock().run();
          break;
        case 'horizontalRule':
          editor.chain().focus().setHorizontalRule().run();
          break;
        case 'indent':
          if (!editor.chain().focus().sinkListItem('taskItem').run()) {
            editor.chain().focus().sinkListItem('listItem').run();
          }
          break;
        case 'outdent':
          if (!editor.chain().focus().liftListItem('taskItem').run()) {
            editor.chain().focus().liftListItem('listItem').run();
          }
          break;
        case 'clearFormatting':
          editor.chain().focus().unsetAllMarks().clearNodes().run();
          break;
        case 'setLink': {
          const href = typeof arg === 'string' ? arg.trim() : '';
          if (href.length > 0) {
            editor.chain().focus().setLink({ href }).run();
          } else {
            editor.chain().focus().unsetLink().run();
          }
          break;
        }
        case 'textAlign':
          editor.chain().focus().setTextAlign(String(arg || 'left')).run();
          break;
        case 'fontSize': {
          const px = Number(arg);
          if (!px || px === 16) {
            editor.chain().focus().unsetFontSize().run();
          } else {
            editor.chain().focus().setFontSize(`${px}px`).run();
          }
          break;
        }
        case 'undo':
          editor.chain().focus().undo().run();
          break;
        case 'redo':
          editor.chain().focus().redo().run();
          break;
        case 'setImageWrap': {
          const sel = editor.state.selection;
          if (
            sel instanceof NodeSelection &&
            sel.node.type.name === 'wrappableImage' &&
            (arg === 'left' || arg === 'center' || arg === 'right')
          ) {
            const pos = sel.from;
            const prevWrap = (sel.node.attrs.wrap as WrapMode) || 'center';
            const prevWidth =
              Number(sel.node.attrs.widthPercent) || DEFAULT_CENTER_WIDTH_PERCENT;
            const nextWidth = adjustWidthForWrapChange(prevWidth, prevWrap, arg);
            let tr = editor.state.tr.setNodeMarkup(pos, undefined, {
              ...sel.node.attrs,
              wrap: arg,
              widthPercent: nextWidth,
            });
            tr = tr.setSelection(NodeSelection.create(tr.doc, pos));
            editor.view.dispatch(tr);
            suppressKeyboard();
          }
          break;
        }
        case 'setImageWidth': {
          const sel = editor.state.selection;
          const rawWidth = Number(arg);
          if (
            sel instanceof NodeSelection &&
            sel.node.type.name === 'wrappableImage' &&
            Number.isFinite(rawWidth) &&
            rawWidth > 0
          ) {
            const pos = sel.from;
            const wrap = (sel.node.attrs.wrap as WrapMode) || 'center';
            const nextWidth = clampWidthPercent(rawWidth, wrap);
            let tr = editor.state.tr.setNodeMarkup(pos, undefined, {
              ...sel.node.attrs,
              widthPercent: nextWidth,
            });
            tr = tr.setSelection(NodeSelection.create(tr.doc, pos));
            editor.view.dispatch(tr);
            suppressKeyboard();
          }
          break;
        }
        case 'moveImageUp':
          if (moveSelectedImageByDelta(editor, -1)) {
            suppressKeyboard();
          }
          break;
        case 'moveImageDown':
          if (moveSelectedImageByDelta(editor, 1)) {
            suppressKeyboard();
          }
          break;
        case 'deleteSelectedImage': {
          const sel = editor.state.selection;
          if (sel instanceof NodeSelection && sel.node.type.name === 'wrappableImage') {
            const pos = sel.from;
            const imageId = String(sel.node.attrs.imageId ?? '');
            editor.view.dispatch(editor.state.tr.delete(pos, pos + sel.node.nodeSize));
            suppressKeyboard();
            postImageDeleted(imageId);
            announceToScreenReader('Image deleted');
          }
          break;
        }
        case 'findQuery':
          editor.commands.setFindQuery(typeof arg === 'string' ? arg : '');
          break;
        case 'findNext':
          editor.commands.findNext();
          break;
        case 'findPrev':
          editor.commands.findPrev();
          break;
        case 'clearFind':
          editor.commands.clearFind();
          break;
      }
      emitSelectionNow(editor);
    },

    flushContent(): string {
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
        debounceTimer = null;
      }
      const payload = buildDocumentPayload(editor);
      return JSON.stringify(payload);
    },

    focusEnd() {
      editorDom.removeAttribute('inputmode');
      editor.commands.focus('end');
    },

    resetForPool() {
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
        debounceTimer = null;
      }
      if (selectionRafId !== null) {
        window.cancelAnimationFrame(selectionRafId);
        selectionRafId = null;
      }
      if (statsDebounceTimer !== null) {
        window.clearTimeout(statsDebounceTimer);
        statsDebounceTimer = null;
      }
      editorDom.removeAttribute('inputmode');
      suppressUpdateEmit = true;
      try {
        editor.commands.setContent({ type: 'doc', content: [{ type: 'paragraph' }] }, false);
        resetEditorStateWithCurrentDoc();
        editor.commands.setTextSelection(1);
      } finally {
        suppressUpdateEmit = false;
      }
      postFindResults(0, 0);
      cachedStatsDoc = null;
      lastSelectionJson = null;
      lastFormattingSig = null;
      window.scrollTo(0, 0);
      emitSelectionNow(editor);
    },

    getMarkdown(): string {
      return tiptapJsonToMarkdown(editor.getJSON());
    },
  };

  window.NoteUpEditor = api;
  postReady();
  emitSelectionNow(editor);
  return api;
}
