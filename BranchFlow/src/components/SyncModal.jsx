import React, { useState } from 'react';
import { X, Cloud, CloudOff, User, Check, RefreshCw, Download } from 'lucide-react';
import { getWorkspaceId, isSupabaseConfigured } from '../services/supabase';
import { APP_VERSION, checkForAppUpdate } from '../utils/version';

export default function SyncModal({ isOpen, onClose, userName, onSaveUserName, syncStatus, updateInfo, onUpdateInfo }) {
  const [nameInput, setNameInput] = useState(userName);
  const [checkingUpdate, setCheckingUpdate] = useState(false);
  const [updateMsg, setUpdateMsg] = useState('');

  if (!isOpen) return null;

  const configured = isSupabaseConfigured();
  const workspaceId = getWorkspaceId();

  const handleCheckUpdate = async () => {
    setCheckingUpdate(true);
    setUpdateMsg('');
    try {
      const info = await checkForAppUpdate();
      onUpdateInfo?.(info);
      setUpdateMsg(
        info.hasUpdate
          ? `New version v${info.latestVersion} is ready!`
          : `You're on the latest version (v${APP_VERSION}).`
      );
    } catch {
      setUpdateMsg('Could not check GitHub releases right now.');
    } finally {
      setCheckingUpdate(false);
    }
  };

  const handleSave = (e) => {
    e.preventDefault();
    onSaveUserName(nameInput.trim() || 'Gokul');
    onClose();
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Sync & Profile</h2>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            <X size={18} />
          </button>
        </div>

        <form onSubmit={handleSave} className="modal-section">
          <label className="field-label">
            <User size={14} /> Your display name (shown on edits)
          </label>
          <div className="inline-form">
            <input
              type="text"
              className="text-input"
              value={nameInput}
              onChange={(e) => setNameInput(e.target.value)}
              placeholder="e.g. Gokul or Roshan"
            />
            <button type="submit" className="primary-btn">
              <Check size={15} /> Save
            </button>
          </div>
          <div className="quick-names">
            <button type="button" className="chip-btn" onClick={() => setNameInput('Gokul')}>
              Gokul
            </button>
            <button type="button" className="chip-btn" onClick={() => setNameInput('Roshan')}>
              Roshan
            </button>
          </div>
        </form>

        <div className="modal-divider" />

        <div className="modal-section">
          <div className={`status-box ${configured ? 'is-live' : 'is-local'}`}>
            {configured ? <Cloud size={18} /> : <CloudOff size={18} />}
            <div>
              <strong>{configured ? 'Supabase Live Sync Active' : 'Running in Local Mode'}</strong>
              <p>
                {configured
                  ? `Syncing workspace "${workspaceId}" — ${syncStatus.label}`
                  : 'Your mind maps are saved in this browser/device right now. Add your free Supabase config to sync live with Roshan.'}
              </p>
            </div>
          </div>

          {!configured && (
            <ol className="setup-steps">
              <li>
                Create a free project at <code>supabase.com</code>.
              </li>
              <li>
                Run the <code>mind_maps</code> SQL snippet from <code>README.md</code> in the <strong>SQL Editor</strong>.
              </li>
              <li>
                Copy your <strong>Project URL</strong> and <strong>anon key</strong> into <code>.env</code> (see <code>.env.example</code>) and restart <code>npm run dev</code>.
              </li>
              <li>
                Both you &amp; Roshan automatically share workspace <code>{workspaceId}</code>.
              </li>
            </ol>
          )}
        </div>

        <div className="modal-divider" />

        <div className="modal-section">
          <div className="update-row">
            <div>
              <strong className="update-title">App Version v{APP_VERSION}</strong>
              {updateMsg && <p className="update-msg">{updateMsg}</p>}
            </div>
            {updateInfo?.hasUpdate ? (
              <a
                className="primary-btn"
                href={updateInfo.downloadUrl}
                target="_blank"
                rel="noopener noreferrer"
              >
                <Download size={14} /> Update v{updateInfo.latestVersion}
              </a>
            ) : (
              <button
                type="button"
                className="chip-btn update-check-btn"
                onClick={handleCheckUpdate}
                disabled={checkingUpdate}
              >
                <RefreshCw size={13} className={checkingUpdate ? 'spin' : ''} />
                <span>{checkingUpdate ? 'Checking...' : 'Check for Update'}</span>
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
