import { Editor } from '@tiptap/core';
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
import { WrappableImage } from './extensions/wrappableImage';
import { extractImageIdsFromDocJson } from './extensions/wrapMath';
import {
  postDismissKeyboard,
  postDocumentChanged,
  postReady,
  postSelectionChanged,
  type DocumentUpdatePayload,
  type EditorThemeTokens,
  type NoteUpEditorApi,
  type SelectionState,
} from './bridge';

function parseFontSizePx(raw: unknown): number {
  if (typeof raw !== 'string') return 16;
  const parsed = parseInt(raw.replace(/[^0-9]/g, ''), 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 16;
}

function buildSelectionState(editor: Editor): SelectionState {
  const textStyleAttrs = editor.getAttributes('textStyle');
  const highlightAttrs = editor.getAttributes('highlight');

  let headingLevel = 0;
  for (const level of [1, 2, 3] as const) {
    if (editor.isActive('heading', { level })) {
      headingLevel = level;
      break;
    }
  }

  let textAlign: SelectionState['textAlign'] = 'left';
  for (const align of ['center', 'right', 'justify'] as const) {
    if (editor.isActive({ textAlign: align })) {
      textAlign = align;
      break;
    }
  }

  let selectedImageId: string | null = null;
  const sel = editor.state.selection;
  if ('node' in sel && sel.node && (sel.node as { type?: { name?: string }; attrs?: Record<string, unknown> }).type?.name === 'wrappableImage') {
    selectedImageId = String((sel.node as { attrs?: Record<string, unknown> }).attrs?.imageId ?? '');
  }

  return {
    bold: editor.isActive('bold'),
    italic: editor.isActive('italic'),
    underline: editor.isActive('underline'),
    strike: editor.isActive('strike'),
    textColor: typeof textStyleAttrs.color === 'string' ? textStyleAttrs.color : null,
    highlightColor: typeof highlightAttrs.color === 'string' ? highlightAttrs.color : null,
    headingLevel,
    bulletList: editor.isActive('bulletList'),
    orderedList: editor.isActive('orderedList'),
    taskList: editor.isActive('taskList'),
    textAlign,
    fontSize: parseFontSizePx(textStyleAttrs.fontSize),
    canUndo: editor.can().undo(),
    canRedo: editor.can().redo(),
    selectedImageId,
  };
}

function buildDocumentPayload(editor: Editor): DocumentUpdatePayload {
  const jsonObj = editor.getJSON();
  return {
    contentJson: JSON.stringify(jsonObj),
    plainText: editor.getText({ blockSeparator: '\n' }).trim(),
    imageIds: extractImageIdsFromDocJson(jsonObj),
  };
}

export function createNoteUpEditor(mountEl: HTMLElement): NoteUpEditorApi {
  let suppressUpdateEmit = false;
  let debounceTimer: number | null = null;

  const editor = new Editor({
    element: mountEl,
    extensions: [
      StarterKit.configure({
        heading: { levels: [1, 2, 3] },
        codeBlock: false,
        blockquote: false,
        horizontalRule: false,
      }),
      Underline,
      TextStyle,
      Color,
      FontSize,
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
      WrappableImage,
    ],
    content: { type: 'doc', content: [{ type: 'paragraph' }] },
    onUpdate({ editor: ed }) {
      if (suppressUpdateEmit) return;
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
      }
      debounceTimer = window.setTimeout(() => {
        postDocumentChanged(buildDocumentPayload(ed));
      }, 350);
      postSelectionChanged(buildSelectionState(ed));
    },
    onSelectionUpdate({ editor: ed }) {
      postSelectionChanged(buildSelectionState(ed));
    },
    onTransaction({ editor: ed }) {
      postSelectionChanged(buildSelectionState(ed));
    },
  });

  // Synchronously suppress the Android soft keyboard when touching an image node,
  // and immediately re-enable it when touching any text area outside an image.
  const editorDom = editor.view.dom as HTMLElement;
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
        suppressUpdateEmit = false;
        postSelectionChanged(buildSelectionState(editor));
      }
    },

    applyTheme(themeJson: string) {
      try {
        const theme = JSON.parse(themeJson) as EditorThemeTokens;
        const root = document.documentElement;
        root.dataset.theme = theme.isDark ? 'dark' : 'light';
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
    },

    execCommand(command: string, argJson?: string) {
      editorDom.removeAttribute('inputmode');
      const arg = argJson ? JSON.parse(argJson) : undefined;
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
      }
      postSelectionChanged(buildSelectionState(editor));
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
  };

  window.NoteUpEditor = api;
  postReady();
  postSelectionChanged(buildSelectionState(editor));
  return api;
}
