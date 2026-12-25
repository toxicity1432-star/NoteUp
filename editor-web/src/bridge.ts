export type WrapMode = 'left' | 'right' | 'center';

export interface SelectionState {
  bold: boolean;
  italic: boolean;
  underline: boolean;
  strike: boolean;
  textColor: string | null;
  highlightColor: string | null;
  headingLevel: number; // 0 = paragraph, 1..3 = H1..H3
  bulletList: boolean;
  orderedList: boolean;
  taskList: boolean;
  blockquote: boolean;
  codeBlock: boolean;
  link: boolean;
  canIndent: boolean;
  canOutdent: boolean;
  textAlign: 'left' | 'center' | 'right' | 'justify';
  fontSize: number; // px, default 16
  canUndo: boolean;
  canRedo: boolean;
  selectedImageId: string | null;
  selectedImageWrap: WrapMode | null;
  selectedImageWidth: number | null;
  wordCount: number;
  charCount: number;
}

export interface EditorThemeTokens {
  isDark: boolean;
  surface: string;
  surfaceVariant: string;
  onSurface: string;
  onSurfaceVariant: string;
  primary: string;
  onPrimary: string;
  primaryContainer: string;
  onPrimaryContainer: string;
  outline: string;
  error: string;
  onError: string;
}

export interface DocumentUpdatePayload {
  contentJson: string;
  plainText: string;
  imageIds: string[];
}

export interface AndroidNativeBridge {
  onEditorReady(): void;
  onDocumentChanged(payloadJson: string): void;
  onSelectionChanged(stateJson: string): void;
  onImagePreviewRequested(imageId: string, src: string): void;
  onImageDeleted(imageId: string): void;
  onDismissKeyboard?(): void;
  onOpenExternalUrl?(url: string): void;
  onImagePasted?(base64Data: string, mimeType: string): void;
  onFindResults?(activeIndex: number, total: number): void;
}

declare global {
  interface Window {
    NoteUpAndroid?: AndroidNativeBridge;
    NoteUpEditor?: NoteUpEditorApi;
  }
}

export interface NoteUpEditorApi {
  setContent(contentJson: string): void;
  applyTheme(themeJson: string): void;
  insertImage(imageId: string, src: string, aspectRatio: number | null): void;
  execCommand(command: string, argJson?: string): void;
  flushContent(): string;
  focusEnd(): void;
  resetForPool(): void;
  getMarkdown(): string;
}

export function postReady(): void {
  window.NoteUpAndroid?.onEditorReady();
}

export function postDocumentChanged(payload: DocumentUpdatePayload): void {
  window.NoteUpAndroid?.onDocumentChanged(JSON.stringify(payload));
}

export function postSelectionChanged(state: SelectionState): void {
  window.NoteUpAndroid?.onSelectionChanged(JSON.stringify(state));
}

export function postSelectionChangedJson(stateJson: string): void {
  window.NoteUpAndroid?.onSelectionChanged(stateJson);
}

export function postImagePreview(imageId: string, src: string): void {
  window.NoteUpAndroid?.onImagePreviewRequested(imageId, src);
}

export function postImageDeleted(imageId: string): void {
  window.NoteUpAndroid?.onImageDeleted(imageId);
}

export function postDismissKeyboard(): void {
  window.NoteUpAndroid?.onDismissKeyboard?.();
}

export function postOpenExternalUrl(url: string): void {
  window.NoteUpAndroid?.onOpenExternalUrl?.(url);
}

export function postImagePasted(base64Data: string, mimeType: string): void {
  window.NoteUpAndroid?.onImagePasted?.(base64Data, mimeType);
}

export function postFindResults(activeIndex: number, total: number): void {
  window.NoteUpAndroid?.onFindResults?.(activeIndex, total);
}

export function announceToScreenReader(message: string): void {
  const el = document.getElementById('a11y-announcer');
  if (!el) return;
  el.textContent = '';
  requestAnimationFrame(() => {
    el.textContent = message;
  });
}
