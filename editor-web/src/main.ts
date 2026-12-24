import './styles.css';
import { createNoteUpEditor } from './editor';

const root = document.getElementById('editor-root');
if (root) {
  createNoteUpEditor(root);
}
