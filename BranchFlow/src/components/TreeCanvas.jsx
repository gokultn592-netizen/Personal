import React, { useEffect, useMemo, useRef, useState, useCallback } from 'react';
import {
  Plus,
  Pencil,
  Trash2,
  ZoomIn,
  ZoomOut,
  Maximize2,
  ChevronRight,
  ChevronLeft,
  ChevronDown,
  ChevronUp,
  ArrowDownUp,
  ArrowLeftRight,
} from 'lucide-react';
import { computeTreeLayout } from '../utils/tree';

export default function TreeCanvas({
  root,
  orientation = 'horizontal',
  onToggleOrientation,
  selectedId,
  onSelect,
  onUpdateTitle,
  onAddChild,
  onAddSibling,
  onDeleteNode,
  onToggleCollapse,
  editingId,
  onStartEdit,
  onStopEdit,
}) {
  const containerRef = useRef(null);
  const inputRef = useRef(null);
  const [transform, setTransform] = useState({ x: 40, y: 40, scale: 1 });
  const [isPanning, setIsPanning] = useState(false);
  const panStateRef = useRef({ active: false, startX: 0, startY: 0, origX: 0, origY: 0 });
  const [draftTitle, setDraftTitle] = useState('');
  const [expandedNodeIds, setExpandedNodeIds] = useState(() => new Set());
  const hasAutoFittedRef = useRef(false);

  const effectiveExpandedIds = useMemo(() => {
    if (!editingId) return expandedNodeIds;
    const next = new Set(expandedNodeIds);
    next.add(editingId);
    return next;
  }, [expandedNodeIds, editingId]);

  const layout = useMemo(
    () => computeTreeLayout(root, { orientation, expandedIds: effectiveExpandedIds }),
    [root, orientation, effectiveExpandedIds]
  );
  const isVertical = orientation === 'vertical';

  const fitToView = useCallback(() => {
    const el = containerRef.current;
    if (!el || layout.nodes.length === 0) return;
    const rect = el.getBoundingClientRect();
    const pad = 48;
    const availW = Math.max(100, rect.width - pad * 2);
    const availH = Math.max(100, rect.height - pad * 2);
    const scaleX = availW / Math.max(1, layout.bounds.width);
    const scaleY = availH / Math.max(1, layout.bounds.height);
    const scale = Math.max(0.35, Math.min(1.15, Math.min(scaleX, scaleY)));
    const x = (rect.width - layout.bounds.width * scale) / 2 - layout.bounds.minX * scale;
    const y = (rect.height - layout.bounds.height * scale) / 2 - layout.bounds.minY * scale;
    setTransform({ x, y, scale });
  }, [layout]);

  // Auto-fit on first mount, when root changes id, or when switching orientation
  useEffect(() => {
    hasAutoFittedRef.current = false;
  }, [root?.id, orientation]);

  useEffect(() => {
    if (!hasAutoFittedRef.current && layout.nodes.length > 0) {
      const id = requestAnimationFrame(() => {
        fitToView();
        hasAutoFittedRef.current = true;
      });
      return () => cancelAnimationFrame(id);
    }
  }, [layout.nodes.length, fitToView]);

  // Focus inline input when entering edit mode
  useEffect(() => {
    if (editingId) {
      const node = layout.nodes.find((n) => n.id === editingId);
      setDraftTitle(node?.title || '');
      requestAnimationFrame(() => {
        if (inputRef.current) {
          inputRef.current.focus();
          inputRef.current.select();
        }
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editingId]);

  // Keyboard shortcuts when canvas is focused
  useEffect(() => {
    const handleKeyDown = (e) => {
      const tag = document.activeElement?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA') return;
      if (!selectedId) return;

      if (e.key === 'Tab') {
        e.preventDefault();
        onAddChild(selectedId);
      } else if (e.key === 'Enter') {
        e.preventDefault();
        if (selectedId === root?.id) {
          onAddChild(selectedId);
        } else {
          onAddSibling(selectedId);
        }
      } else if (e.key === 'F2') {
        e.preventDefault();
        onStartEdit(selectedId);
      } else if ((e.key === 'Delete' || e.key === 'Backspace') && selectedId !== root?.id) {
        e.preventDefault();
        onDeleteNode(selectedId);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [selectedId, root?.id, onAddChild, onAddSibling, onDeleteNode, onStartEdit]);

  const handlePointerDown = (e) => {
    // Only pan when clicking the background canvas itself
    if (e.target.closest('.tree-node') || e.target.closest('.canvas-controls')) return;
    panStateRef.current = {
      active: true,
      startX: e.clientX,
      startY: e.clientY,
      origX: transform.x,
      origY: transform.y,
    };
    setIsPanning(true);
    e.currentTarget.setPointerCapture?.(e.pointerId);
  };

  const handlePointerMove = (e) => {
    if (!panStateRef.current.active) return;
    const dx = e.clientX - panStateRef.current.startX;
    const dy = e.clientY - panStateRef.current.startY;
    setTransform((prev) => ({
      ...prev,
      x: panStateRef.current.origX + dx,
      y: panStateRef.current.origY + dy,
    }));
  };

  const handlePointerUp = () => {
    panStateRef.current.active = false;
    setIsPanning(false);
  };

  const handleWheel = (e) => {
    if (!containerRef.current) return;
    e.preventDefault();
    const rect = containerRef.current.getBoundingClientRect();
    const pointerX = e.clientX - rect.left;
    const pointerY = e.clientY - rect.top;
    const factor = e.deltaY < 0 ? 1.1 : 0.91;

    setTransform((prev) => {
      const nextScale = Math.max(0.25, Math.min(2.2, prev.scale * factor));
      const worldX = (pointerX - prev.x) / prev.scale;
      const worldY = (pointerY - prev.y) / prev.scale;
      return {
        scale: nextScale,
        x: pointerX - worldX * nextScale,
        y: pointerY - worldY * nextScale,
      };
    });
  };

  const zoomBy = (factor) => {
    const el = containerRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    const cx = rect.width / 2;
    const cy = rect.height / 2;
    setTransform((prev) => {
      const nextScale = Math.max(0.25, Math.min(2.2, prev.scale * factor));
      const worldX = (cx - prev.x) / prev.scale;
      const worldY = (cy - prev.y) / prev.scale;
      return {
        scale: nextScale,
        x: cx - worldX * nextScale,
        y: cy - worldY * nextScale,
      };
    });
  };

  const toggleNodeExpand = (nodeId) => {
    setExpandedNodeIds((prev) => {
      const next = new Set(prev);
      if (next.has(nodeId)) {
        next.delete(nodeId);
      } else {
        next.add(nodeId);
      }
      return next;
    });
  };

  const canvasWidth = Math.max(1200, layout.bounds.maxX + 200);
  const canvasHeight = Math.max(800, layout.bounds.maxY + 200);

  return (
    <div
      ref={containerRef}
      className={`tree-canvas ${isPanning ? 'panning' : ''}`}
      onPointerDown={handlePointerDown}
      onPointerMove={handlePointerMove}
      onPointerUp={handlePointerUp}
      onPointerCancel={handlePointerUp}
      onWheel={handleWheel}
    >
      <div
        className="tree-stage"
        style={{
          transform: `translate(${transform.x}px, ${transform.y}px) scale(${transform.scale})`,
          width: `${canvasWidth}px`,
          height: `${canvasHeight}px`,
        }}
      >
        <svg className="tree-edges" width={canvasWidth} height={canvasHeight}>
          {layout.edges.map((edge) => {
            let d;
            if (isVertical) {
              const dy = edge.toY - edge.fromY;
              const c1y = edge.fromY + dy * 0.48;
              const c2y = edge.toY - dy * 0.48;
              d = `M ${edge.fromX} ${edge.fromY} C ${edge.fromX} ${c1y}, ${edge.toX} ${c2y}, ${edge.toX} ${edge.toY}`;
            } else {
              const dx = edge.toX - edge.fromX;
              const c1x = edge.fromX + dx * 0.48;
              const c2x = edge.toX - dx * 0.48;
              d = `M ${edge.fromX} ${edge.fromY} C ${c1x} ${edge.fromY}, ${c2x} ${edge.toY}, ${edge.toX} ${edge.toY}`;
            }
            return (
              <path
                key={edge.id}
                d={d}
                fill="none"
                stroke={edge.color}
                strokeOpacity={edge.depth === 1 ? 0.72 : 0.48}
                strokeWidth={edge.depth === 1 ? 2.6 : 1.9}
                strokeLinecap="round"
              />
            );
          })}
        </svg>

        {layout.nodes.map((node) => {
          const isSelected = node.id === selectedId;
          const isEditing = node.id === editingId;
          const isRoot = node.depth === 0;

          return (
            <div
              key={node.id}
              className={`tree-node ${isRoot ? 'is-root' : ''} ${isSelected ? 'is-selected' : ''} ${node.isExpanded ? 'is-expanded' : ''}`}
              style={{
                left: `${node.x}px`,
                top: `${node.y}px`,
                width: `${node.width}px`,
                height: `${node.height}px`,
                '--node-color': node.color,
              }}
              onClick={(e) => {
                e.stopPropagation();
                onSelect(node.id);
              }}
              onDoubleClick={(e) => {
                e.stopPropagation();
                if (node.isTruncated) {
                  toggleNodeExpand(node.id);
                } else {
                  onStartEdit(node.id);
                }
              }}
            >
              {!isRoot && <span className="node-accent" />}

              {isEditing ? (
                <input
                  ref={inputRef}
                  className="node-input"
                  value={draftTitle}
                  onChange={(e) => setDraftTitle(e.target.value)}
                  onBlur={() => {
                    const trimmed = draftTitle.trim();
                    if (trimmed) onUpdateTitle(editingId, trimmed);
                    onStopEdit();
                  }}
                  onKeyDown={(e) => {
                    e.stopPropagation();
                    if (e.key === 'Enter') {
                      const trimmed = draftTitle.trim();
                      if (trimmed) onUpdateTitle(editingId, trimmed);
                      onStopEdit();
                    }
                    if (e.key === 'Escape') onStopEdit();
                  }}
                />
              ) : (
                <span className="node-label" title={node.title}>
                  {node.title}
                </span>
              )}

              {/* Floating quick actions */}
              <div className="node-actions" onClick={(e) => e.stopPropagation()}>
                <button
                  type="button"
                  className="node-action-btn"
                  title="Rename (F2)"
                  onClick={() => onStartEdit(node.id)}
                >
                  <Pencil size={11} />
                </button>
                <button
                  type="button"
                  className="node-action-btn add"
                  title="Add subtopic (Tab)"
                  onClick={() => onAddChild(node.id)}
                >
                  <Plus size={13} strokeWidth={2.5} />
                </button>
                {!isRoot && (
                  <button
                    type="button"
                    className="node-action-btn danger"
                    title="Delete topic (Del)"
                    onClick={() => onDeleteNode(node.id)}
                  >
                    <Trash2 size={12} />
                  </button>
                )}
              </div>

              {/* Collapse / Expand toggle */}
              {node.childCount > 0 && (
                <button
                  type="button"
                  className={`collapse-toggle ${isVertical ? 'is-vertical' : ''} ${node.collapsed ? 'is-collapsed' : ''}`}
                  title={node.collapsed ? 'Expand subtopics' : 'Collapse subtopics'}
                  onClick={(e) => {
                    e.stopPropagation();
                    onToggleCollapse(node.id);
                  }}
                >
                  {node.collapsed ? (
                    <>
                      <span>{node.childCount}</span>
                      {isVertical ? <ChevronDown size={10} /> : <ChevronRight size={10} />}
                    </>
                  ) : isVertical ? (
                    <ChevronUp size={10} />
                  ) : (
                    <ChevronLeft size={10} />
                  )}
                </button>
              )}
            </div>
          );
        })}
      </div>

      {/* Bottom canvas controls */}
      <div className="canvas-controls">
        {onToggleOrientation && (
          <>
            <button
              type="button"
              className="orientation-btn"
              onClick={onToggleOrientation}
              title={isVertical ? 'Switch to horizontal tree' : 'Switch to vertical tree'}
            >
              {isVertical ? <ArrowLeftRight size={15} /> : <ArrowDownUp size={15} />}
              <span>{isVertical ? 'Horizontal' : 'Vertical'}</span>
            </button>
            <div className="controls-divider" />
          </>
        )}
        <button type="button" onClick={() => zoomBy(0.85)} title="Zoom out">
          <ZoomOut size={16} />
        </button>
        <span className="zoom-readout">{Math.round(transform.scale * 100)}%</span>
        <button type="button" onClick={() => zoomBy(1.18)} title="Zoom in">
          <ZoomIn size={16} />
        </button>
        <div className="controls-divider" />
        <button type="button" onClick={fitToView} title="Fit tree to screen">
          <Maximize2 size={15} />
        </button>
      </div>

      <div className="canvas-hint">
        Double-click to rename · <strong>Tab</strong> add subtopic · <strong>Enter</strong> add sibling
      </div>
    </div>
  );
}
