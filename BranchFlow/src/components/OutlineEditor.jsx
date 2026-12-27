import React, { useEffect, useRef, useState } from 'react';
import { IndentIncrease, IndentDecrease, Info } from 'lucide-react';
import { treeToOutline, outlineToTree } from '../utils/tree';

export default function OutlineEditor({ mapId, root, onChangeTree, nodeCount, depth }) {
  const [text, setText] = useState(() => treeToOutline(root));
  const lastLocalEditAtRef = useRef(0);
  const lastMapIdRef = useRef(mapId);
  const isFocusedRef = useRef(false);
  const textareaRef = useRef(null);

  // Sync incoming tree changes (from canvas edits or remote Supabase updates) into textarea
  useEffect(() => {
    const serialized = treeToOutline(root);

    // Always replace text immediately when switching to a different mind map
    if (lastMapIdRef.current !== mapId) {
      lastMapIdRef.current = mapId;
      lastLocalEditAtRef.current = 0;
      setText(serialized);
      return;
    }

    // Never hijack the textarea or jump the cursor while the user is actively typing
    const msSinceLocalEdit = Date.now() - lastLocalEditAtRef.current;
    if (isFocusedRef.current && msSinceLocalEdit < 1500) {
      return;
    }

    // Skip update if the parsed structure already matches what's in the textarea
    // (preserves blank lines, trailing spaces, and cursor position!)
    const currentParsed = treeToOutline(outlineToTree(text, root));
    if (currentParsed === serialized) {
      return;
    }

    setText(serialized);
  }, [mapId, root]);

  const emitChange = (nextText) => {
    setText(nextText);
    lastLocalEditAtRef.current = Date.now();
    const nextRoot = outlineToTree(nextText, root);
    onChangeTree(nextRoot);
  };

  const handleKeyDown = (e) => {
    const el = e.target;
    const { selectionStart, selectionEnd, value } = el;

    if (e.key === 'Tab') {
      e.preventDefault();
      // Find start of line(s) covered by selection
      const lineStart = value.lastIndexOf('\n', selectionStart - 1) + 1;
      const lineEndIdx = value.indexOf('\n', selectionEnd);
      const lineEnd = lineEndIdx === -1 ? value.length : lineEndIdx;
      const block = value.slice(lineStart, lineEnd);

      let updatedBlock;
      let delta = 0;

      if (e.shiftKey) {
        updatedBlock = block
          .split('\n')
          .map((line) => {
            if (line.startsWith('  ')) {
              delta -= 2;
              return line.slice(2);
            }
            if (line.startsWith(' ')) {
              delta -= 1;
              return line.slice(1);
            }
            return line;
          })
          .join('\n');
      } else {
        updatedBlock = block
          .split('\n')
          .map((line) => {
            delta += 2;
            return '  ' + line;
          })
          .join('\n');
      }

      const nextValue = value.slice(0, lineStart) + updatedBlock + value.slice(lineEnd);
      emitChange(nextValue);

      requestAnimationFrame(() => {
        if (textareaRef.current) {
          const shift = e.shiftKey ? Math.max(-2, delta) : 2;
          textareaRef.current.selectionStart = Math.max(lineStart, selectionStart + shift);
          textareaRef.current.selectionEnd = Math.max(lineStart, selectionEnd + delta);
        }
      });
    } else if (e.key === 'Enter') {
      // Preserve current line's indentation automatically
      const lineStart = value.lastIndexOf('\n', selectionStart - 1) + 1;
      const currentLine = value.slice(lineStart, selectionStart);
      const indentMatch = currentLine.match(/^(\s*)/);
      const indent = indentMatch ? indentMatch[1] : '';
      if (indent.length > 0) {
        e.preventDefault();
        const nextValue = value.slice(0, selectionStart) + '\n' + indent + value.slice(selectionEnd);
        emitChange(nextValue);
        requestAnimationFrame(() => {
          if (textareaRef.current) {
            const pos = selectionStart + 1 + indent.length;
            textareaRef.current.selectionStart = pos;
            textareaRef.current.selectionEnd = pos;
          }
        });
      }
    }
  };

  const adjustSelectionIndent = (dir) => {
    const el = textareaRef.current;
    if (!el) return;
    const { selectionStart, selectionEnd, value } = el;
    const lineStart = value.lastIndexOf('\n', selectionStart - 1) + 1;
    const lineEndIdx = value.indexOf('\n', selectionEnd);
    const lineEnd = lineEndIdx === -1 ? value.length : lineEndIdx;
    const line = value.slice(lineStart, lineEnd);

    let nextLine = line;
    if (dir > 0) {
      nextLine = '  ' + line;
    } else if (line.startsWith('  ')) {
      nextLine = line.slice(2);
    } else if (line.startsWith(' ')) {
      nextLine = line.slice(1);
    }

    const nextValue = value.slice(0, lineStart) + nextLine + value.slice(lineEnd);
    emitChange(nextValue);
    el.focus();
  };

  return (
    <div className="outline-panel">
      <div className="outline-header">
        <div className="outline-title-group">
          <span className="outline-heading">Outline</span>
          <span className="outline-badge">{nodeCount} topics</span>
          <span className="outline-badge">{depth} levels</span>
        </div>
        <div className="outline-toolbar">
          <button type="button" onClick={() => adjustSelectionIndent(-1)} title="Outdent line (Shift+Tab)">
            <IndentDecrease size={15} />
          </button>
          <button type="button" onClick={() => adjustSelectionIndent(1)} title="Indent line (Tab)">
            <IndentIncrease size={15} />
          </button>
        </div>
      </div>

      <textarea
        ref={textareaRef}
        className="outline-textarea"
        value={text}
        onFocus={() => {
          isFocusedRef.current = true;
        }}
        onBlur={() => {
          isFocusedRef.current = false;
          // Re-normalize cleanly once the user leaves the editor
          const serialized = treeToOutline(root);
          setText(serialized);
        }}
        onChange={(e) => emitChange(e.target.value)}
        onKeyDown={handleKeyDown}
        spellCheck={false}
        placeholder={`Main Topic\n  Subtopic 1\n    Detail A\n  Subtopic 2`}
      />

      <div className="outline-footer">
        <Info size={13} />
        <span>Indent with 2 spaces or <strong>Tab</strong> to create subtopics. Changes sync live with the tree.</span>
      </div>
    </div>
  );
}
