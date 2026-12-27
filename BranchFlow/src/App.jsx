import React, { useEffect, useMemo, useRef, useState, useCallback } from 'react';
import {
  GitBranch,
  Plus,
  Trash2,
  PanelLeft,
  Columns2,
  FileText,
  Network,
  Sun,
  Moon,
  Download,
  Upload,
  X,
  ArrowDownCircle,
} from 'lucide-react';
import { Capacitor } from '@capacitor/core';
import TreeCanvas from './components/TreeCanvas';
import OutlineEditor from './components/OutlineEditor';
import SyncModal from './components/SyncModal';
import UpdateModal from './components/UpdateModal';
import { checkForAppUpdate } from './utils/version';
import {
  createDefaultMap,
  addChildNode,
  addSiblingNode,
  deleteNodeById,
  updateNodeById,
  countNodes,
  getTreeDepth,
  createId,
} from './utils/tree';
import {
  subscribeToMaps,
  saveLocalMaps,
  saveMapToCloud,
  deleteMapFromCloud,
  getStoredUserName,
  setStoredUserName,
  isSupabaseConfigured,
} from './services/supabase';

const THEME_KEY = 'branchflow_theme_v1';
const ORIENTATION_KEY = 'branchflow_orientation_v1';

function formatRelativeTime(ts) {
  if (!ts) return '';
  const diff = Math.floor((Date.now() - ts) / 1000);
  if (diff < 10) return 'just now';
  if (diff < 60) return `${diff}s ago`;
  if (diff < 3600) return `${Math.floor(diff / 60)}m ago`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}h ago`;
  return new Date(ts).toLocaleDateString();
}

export default function App() {
  const [maps, setMaps] = useState([]);
  const [activeMapId, setActiveMapId] = useState(null);
  const [selectedNodeId, setSelectedNodeId] = useState(null);
  const [editingNodeId, setEditingNodeId] = useState(null);
  const [sidebarOpen, setSidebarOpen] = useState(() => window.innerWidth >= 900);
  const [viewMode, setViewMode] = useState(() => (window.innerWidth >= 820 ? 'split' : 'tree'));
  const [theme, setTheme] = useState(() => {
    try {
      return localStorage.getItem(THEME_KEY) || 'light';
    } catch {
      return 'light';
    }
  });
  const [orientation, setOrientation] = useState(() => {
    try {
      return localStorage.getItem(ORIENTATION_KEY) || 'horizontal';
    } catch {
      return 'horizontal';
    }
  });
  const [userName, setUserName] = useState(() => getStoredUserName());
  const [syncStatus, setSyncStatus] = useState({ mode: 'local', label: 'Local mode' });
  const [syncModalOpen, setSyncModalOpen] = useState(false);
  const [isMobile, setIsMobile] = useState(() => window.innerWidth < 820);
  const [titleDraft, setTitleDraft] = useState('');
  const [isEditingTitle, setIsEditingTitle] = useState(false);
  const [updateInfo, setUpdateInfo] = useState(null);
  const [updateModalOpen, setUpdateModalOpen] = useState(false);
  const fileInputRef = useRef(null);
  const cloudSaveTimerRef = useRef(null);

  // Responsive listener
  useEffect(() => {
    const onResize = () => {
      const mobile = window.innerWidth < 820;
      setIsMobile(mobile);
      if (mobile && viewMode === 'split') setViewMode('tree');
    };
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, [viewMode]);

  // Apply theme
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    try {
      localStorage.setItem(THEME_KEY, theme);
    } catch {
      // ignore
    }
  }, [theme]);

  // Persist tree orientation preference locally (browser & Capacitor mobile)
  useEffect(() => {
    try {
      localStorage.setItem(ORIENTATION_KEY, orientation);
    } catch {
      // ignore
    }
  }, [orientation]);

  // Subscribe to Supabase (or localStorage fallback)
  useEffect(() => {
    const unsubscribe = subscribeToMaps(
      (incomingMaps) => {
        if (!incomingMaps || incomingMaps.length === 0) {
          const starter = createDefaultMap();
          setMaps([starter]);
          setActiveMapId(starter.id);
          setSelectedNodeId(starter.root.id);
          saveLocalMaps([starter]);
          if (isSupabaseConfigured()) {
            saveMapToCloud(starter);
          }
          return;
        }
        setMaps(incomingMaps);
        setActiveMapId((prev) => {
          if (prev && incomingMaps.some((m) => m.id === prev)) return prev;
          return incomingMaps[0].id;
        });
      },
      (status) => setSyncStatus(status)
    );
    return () => unsubscribe?.();
  }, []);

  const activeMap = useMemo(
    () => maps.find((m) => m.id === activeMapId) || maps[0] || null,
    [maps, activeMapId]
  );

  // Ensure a node is selected when switching maps
  useEffect(() => {
    if (activeMap?.root) {
      setSelectedNodeId((prev) => prev || activeMap.root.id);
    }
  }, [activeMap?.id]);

  const persistMap = useCallback(
    (nextMap, immediateCloud = false) => {
      setMaps((prev) => {
        const updated = prev.map((m) => (m.id === nextMap.id ? nextMap : m));
        saveLocalMaps(updated);
        return updated;
      });

      if (cloudSaveTimerRef.current) clearTimeout(cloudSaveTimerRef.current);
      if (immediateCloud) {
        saveMapToCloud(nextMap);
      } else {
        cloudSaveTimerRef.current = setTimeout(() => {
          saveMapToCloud(nextMap);
        }, 280);
      }
    },
    []
  );

  const updateActiveRoot = useCallback(
    (nextRoot, immediateCloud = false) => {
      if (!activeMap) return;
      const nextMap = {
        ...activeMap,
        root: nextRoot,
        updatedAt: Date.now(),
        updatedBy: userName,
      };
      persistMap(nextMap, immediateCloud);
    },
    [activeMap, userName, persistMap]
  );

  // Check GitHub Releases on app open; on Android, show skippable popup whenever an update exists
  useEffect(() => {
    checkForAppUpdate()
      .then((info) => {
        if (info?.hasUpdate) {
          setUpdateInfo(info);
          if (Capacitor.isNativePlatform()) {
            setUpdateModalOpen(true);
          }
        }
      })
      .catch(() => {});
  }, []);

  // Keep top-bar title draft in sync when switching maps or receiving remote edits (not while typing)
  useEffect(() => {
    if (!isEditingTitle) {
      setTitleDraft(activeMap?.title ?? '');
    }
  }, [activeMap?.id, activeMap?.title, isEditingTitle]);

  const handleRenameMap = (title, immediateCloud = false) => {
    if (!activeMap) return;
    const clean = title.trim() || 'Untitled Mind Map';
    persistMap({ ...activeMap, title: clean, updatedAt: Date.now(), updatedBy: userName }, immediateCloud);
  };

  const commitTitleDraft = () => {
    setIsEditingTitle(false);
    if (!activeMap) return;
    const clean = titleDraft.trim() || 'Untitled Mind Map';
    setTitleDraft(clean);
    if (clean !== activeMap.title) {
      handleRenameMap(clean, true);
    }
  };

  const handleCreateMap = () => {
    const now = Date.now();
    const newMap = {
      id: 'map_' + now.toString(36) + '_' + Math.random().toString(36).slice(2, 5),
      title: 'Untitled Mind Map',
      updatedAt: now,
      updatedBy: userName,
      root: {
        id: createId(),
        title: 'Main Topic',
        collapsed: false,
        children: [
          { id: createId(), title: 'Subtopic 1', collapsed: false, children: [] },
          { id: createId(), title: 'Subtopic 2', collapsed: false, children: [] },
        ],
      },
    };
    setMaps((prev) => {
      const next = [newMap, ...prev];
      saveLocalMaps(next);
      return next;
    });
    setActiveMapId(newMap.id);
    setSelectedNodeId(newMap.root.id);
    saveMapToCloud(newMap);
    if (isMobile) setSidebarOpen(false);
  };

  const handleDeleteMap = (mapId) => {
    if (maps.length <= 1) return;
    const nextMaps = maps.filter((m) => m.id !== mapId);
    setMaps(nextMaps);
    saveLocalMaps(nextMaps);
    deleteMapFromCloud(mapId);
    if (activeMapId === mapId) {
      setActiveMapId(nextMaps[0].id);
      setSelectedNodeId(nextMaps[0].root.id);
    }
  };

  const handleAddChild = useCallback(
    (parentId) => {
      if (!activeMap) return;
      const { nextRoot, newNodeId } = addChildNode(activeMap.root, parentId, 'New Subtopic');
      updateActiveRoot(nextRoot, true);
      setSelectedNodeId(newNodeId);
      setEditingNodeId(newNodeId);
    },
    [activeMap, updateActiveRoot]
  );

  const handleAddSibling = useCallback(
    (targetId) => {
      if (!activeMap) return;
      const { nextRoot, newNodeId } = addSiblingNode(activeMap.root, targetId, 'New Subtopic');
      updateActiveRoot(nextRoot, true);
      setSelectedNodeId(newNodeId);
      setEditingNodeId(newNodeId);
    },
    [activeMap, updateActiveRoot]
  );

  const handleDeleteNode = useCallback(
    (targetId) => {
      if (!activeMap || targetId === activeMap.root.id) return;
      const nextRoot = deleteNodeById(activeMap.root, targetId);
      updateActiveRoot(nextRoot, true);
      setSelectedNodeId(activeMap.root.id);
      setEditingNodeId(null);
    },
    [activeMap, updateActiveRoot]
  );

  const handleUpdateNodeTitle = useCallback(
    (nodeId, title) => {
      if (!activeMap) return;
      const nextRoot = updateNodeById(activeMap.root, nodeId, (node) => ({ ...node, title }));
      updateActiveRoot(nextRoot, true);
    },
    [activeMap, updateActiveRoot]
  );

  const handleToggleCollapse = useCallback(
    (nodeId) => {
      if (!activeMap) return;
      const nextRoot = updateNodeById(activeMap.root, nodeId, (node) => ({
        ...node,
        collapsed: !node.collapsed,
      }));
      updateActiveRoot(nextRoot, true);
    },
    [activeMap, updateActiveRoot]
  );

  const handleSaveUserName = (name) => {
    setUserName(name);
    setStoredUserName(name);
  };

  const handleExportJson = () => {
    if (!activeMap) return;
    const blob = new Blob([JSON.stringify(activeMap, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${(activeMap.title || 'mindmap').replace(/[^a-z0-9-_]+/gi, '_')}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleImportJson = (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const parsed = JSON.parse(reader.result);
        if (!parsed || !parsed.root || typeof parsed.root.title !== 'string') return;
        const imported = {
          ...parsed,
          id: 'map_' + Date.now().toString(36),
          updatedAt: Date.now(),
          updatedBy: userName,
        };
        setMaps((prev) => {
          const next = [imported, ...prev];
          saveLocalMaps(next);
          return next;
        });
        setActiveMapId(imported.id);
        setSelectedNodeId(imported.root.id);
        saveMapToCloud(imported);
      } catch (err) {
        console.error('Invalid JSON import:', err);
      }
    };
    reader.readAsText(file);
    e.target.value = '';
  };

  const nodeCount = activeMap ? countNodes(activeMap.root) : 0;
  const depth = activeMap ? getTreeDepth(activeMap.root) : 0;

  return (
    <div className="app-shell">
      {/* Top Bar */}
      <header className="topbar">
        <div className="topbar-left">
          <button
            type="button"
            className="icon-btn"
            onClick={() => setSidebarOpen((v) => !v)}
            title="Toggle maps sidebar"
          >
            <PanelLeft size={18} />
          </button>

          <div className="brand">
            <div className="brand-icon">
              <GitBranch size={16} />
            </div>
            <span className="brand-name">BranchFlow</span>
          </div>

          {activeMap && (
            <input
              className="map-title-input"
              value={isEditingTitle ? titleDraft : activeMap.title}
              placeholder="Map name..."
              onFocus={(e) => {
                setIsEditingTitle(true);
                setTitleDraft(activeMap.title);
                e.target.select();
              }}
              onChange={(e) => setTitleDraft(e.target.value)}
              onBlur={commitTitleDraft}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.currentTarget.blur();
                } else if (e.key === 'Escape') {
                  setTitleDraft(activeMap.title);
                  setIsEditingTitle(false);
                  e.currentTarget.blur();
                }
              }}
              aria-label="Mind map title"
            />
          )}
        </div>

        <div className="topbar-center">
          <div className="segmented-control">
            <button
              type="button"
              className={viewMode === 'tree' ? 'active' : ''}
              onClick={() => setViewMode('tree')}
            >
              <Network size={14} />
              <span>Tree</span>
            </button>
            {!isMobile && (
              <button
                type="button"
                className={viewMode === 'split' ? 'active' : ''}
                onClick={() => setViewMode('split')}
              >
                <Columns2 size={14} />
                <span>Split</span>
              </button>
            )}
            <button
              type="button"
              className={viewMode === 'outline' ? 'active' : ''}
              onClick={() => setViewMode('outline')}
            >
              <FileText size={14} />
              <span>Outline</span>
            </button>
          </div>
        </div>

        <div className="topbar-right">
          {updateInfo?.hasUpdate && (
            <a
              className="update-pill"
              href={updateInfo.downloadUrl}
              target="_blank"
              rel="noopener noreferrer"
              title={`Download BranchFlow v${updateInfo.latestVersion} APK`}
            >
              <ArrowDownCircle size={14} />
              <span>v{updateInfo.latestVersion}</span>
            </a>
          )}

          <button
            type="button"
            className="icon-btn"
            onClick={handleExportJson}
            title="Export JSON"
          >
            <Download size={16} />
          </button>

          <button
            type="button"
            className="icon-btn"
            onClick={() => fileInputRef.current?.click()}
            title="Import JSON"
          >
            <Upload size={16} />
          </button>
          <input
            ref={fileInputRef}
            type="file"
            accept="application/json"
            hidden
            onChange={handleImportJson}
          />

          <button
            type="button"
            className="icon-btn"
            onClick={() => setTheme((t) => (t === 'light' ? 'dark' : 'light'))}
            title="Toggle light/dark theme"
          >
            {theme === 'light' ? <Moon size={16} /> : <Sun size={16} />}
          </button>
        </div>
      </header>

      {/* Main Content */}
      <div className="workspace">
        {/* Sidebar */}
        {sidebarOpen && (
          <>
            {isMobile && <div className="sidebar-backdrop" onClick={() => setSidebarOpen(false)} />}
            <aside className="sidebar">
              <div className="sidebar-header">
                <span>Mind Maps</span>
                <div className="sidebar-header-actions">
                  <button type="button" className="new-map-btn" onClick={handleCreateMap}>
                    <Plus size={14} /> New
                  </button>
                  {isMobile && (
                    <button type="button" className="icon-btn" onClick={() => setSidebarOpen(false)}>
                      <X size={16} />
                    </button>
                  )}
                </div>
              </div>

              <div className="map-list">
                {maps.map((m) => {
                  const isActive = m.id === activeMap?.id;
                  return (
                    <div
                      key={m.id}
                      className={`map-item ${isActive ? 'is-active' : ''}`}
                      onClick={() => {
                        setActiveMapId(m.id);
                        setSelectedNodeId(m.root.id);
                        setEditingNodeId(null);
                        if (isMobile) setSidebarOpen(false);
                      }}
                    >
                      <div className="map-item-body">
                        <div className="map-item-title">{m.title || 'Untitled'}</div>
                        <div className="map-item-meta">
                          {countNodes(m.root)} nodes · {m.updatedBy || 'Gokul'} · {formatRelativeTime(m.updatedAt)}
                        </div>
                      </div>
                      {maps.length > 1 && (
                        <button
                          type="button"
                          className="map-delete-btn"
                          title="Delete mind map"
                          onClick={(e) => {
                            e.stopPropagation();
                            handleDeleteMap(m.id);
                          }}
                        >
                          <Trash2 size={13} />
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>

              <div className="sidebar-footer">
                <button
                  type="button"
                  className="sidebar-profile-btn"
                  onClick={() => setSyncModalOpen(true)}
                >
                  <span className="avatar-dot">{(userName || 'G')[0].toUpperCase()}</span>
                  <div className="profile-info">
                    <strong>{userName}</strong>
                    <span>{syncStatus.mode === 'live' ? 'Synced with Roshan' : 'Setup Supabase sync'}</span>
                  </div>
                </button>
              </div>
            </aside>
          </>
        )}

        {/* Editor Area */}
        <main className={`editor-area mode-${viewMode}`}>
          {activeMap && (viewMode === 'split' || viewMode === 'outline') && (
            <section className="pane pane-outline">
              <OutlineEditor
                mapId={activeMap.id}
                root={activeMap.root}
                onChangeTree={(nextRoot) => updateActiveRoot(nextRoot, false)}
                nodeCount={nodeCount}
                depth={depth}
              />
            </section>
          )}

          {activeMap && (viewMode === 'split' || viewMode === 'tree') && (
            <section className="pane pane-tree">
              <TreeCanvas
                root={activeMap.root}
                orientation={orientation}
                onToggleOrientation={() =>
                  setOrientation((prev) => (prev === 'horizontal' ? 'vertical' : 'horizontal'))
                }
                selectedId={selectedNodeId}
                onSelect={setSelectedNodeId}
                onUpdateTitle={handleUpdateNodeTitle}
                onAddChild={handleAddChild}
                onAddSibling={handleAddSibling}
                onDeleteNode={handleDeleteNode}
                onToggleCollapse={handleToggleCollapse}
                editingId={editingNodeId}
                onStartEdit={setEditingNodeId}
                onStopEdit={() => setEditingNodeId(null)}
              />
            </section>
          )}
        </main>
      </div>

      <SyncModal
        isOpen={syncModalOpen}
        onClose={() => setSyncModalOpen(false)}
        userName={userName}
        onSaveUserName={handleSaveUserName}
        syncStatus={syncStatus}
        updateInfo={updateInfo}
        onUpdateInfo={setUpdateInfo}
      />

      <UpdateModal
        isOpen={updateModalOpen}
        updateInfo={updateInfo}
        onSkip={() => setUpdateModalOpen(false)}
      />
    </div>
  );
}
