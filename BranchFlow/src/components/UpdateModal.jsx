import React from 'react';
import { Download, Sparkles, X } from 'lucide-react';
import { APP_VERSION } from '../utils/version';

export default function UpdateModal({ isOpen, updateInfo, onSkip }) {
  if (!isOpen || !updateInfo?.hasUpdate) return null;

  return (
    <div className="modal-backdrop" onClick={onSkip}>
      <div className="modal-card update-modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <div className="update-modal-title">
            <Sparkles size={18} className="update-sparkle" />
            <h2>Update Available</h2>
          </div>
          <button type="button" className="icon-btn" onClick={onSkip} aria-label="Skip for now">
            <X size={18} />
          </button>
        </div>

        <div className="modal-section">
          <div className="update-version-pills">
            <span className="version-tag">Current: v{APP_VERSION}</span>
            <span className="version-arrow">→</span>
            <span className="version-tag is-new">New: v{updateInfo.latestVersion}</span>
          </div>

          {updateInfo.notes && (
            <p className="update-notes-text">{updateInfo.notes}</p>
          )}

          <div className="update-modal-actions">
            <button type="button" className="chip-btn update-skip-btn" onClick={onSkip}>
              Later
            </button>
            <a
              className="primary-btn update-download-btn"
              href={updateInfo.downloadUrl}
              target="_blank"
              rel="noopener noreferrer"
            >
              <Download size={15} /> Download APK
            </a>
          </div>
        </div>
      </div>
    </div>
  );
}
