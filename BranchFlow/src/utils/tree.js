// Core tree data structure, bidirectional outline parser/serializer,
// and tidy horizontal tree layout algorithm.

export const BRANCH_COLORS = [
  '#6366f1', // indigo
  '#0ea5e9', // sky
  '#10b981', // emerald
  '#f59e0b', // amber
  '#ec4899', // pink
  '#8b5cf6', // violet
  '#14b8a6', // teal
  '#f43f5e', // rose
];

export function createId() {
  return 'n_' + Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
}

export function createNode(title = 'New Topic', children = [], collapsed = false) {
  return {
    id: createId(),
    title,
    collapsed,
    children,
  };
}

export function createDefaultMap() {
  const now = Date.now();
  return {
    id: 'map_' + now.toString(36),
    title: 'Project Ideas',
    updatedAt: now,
    updatedBy: 'Gokul',
    root: {
      id: 'root_1',
      title: 'Mind Map App',
      collapsed: false,
      children: [
        {
          id: 'n_core',
          title: 'Core Features',
          collapsed: false,
          children: [
            { id: 'n_tree', title: 'Interactive Tree View', collapsed: false, children: [] },
            { id: 'n_outline', title: 'Synced Outline Editor', collapsed: false, children: [] },
            { id: 'n_collapse', title: 'Collapse & Expand', collapsed: false, children: [] },
          ],
        },
        {
          id: 'n_sync',
          title: 'Real-Time Sync',
          collapsed: false,
          children: [
            { id: 'n_sb', title: 'Supabase Realtime', collapsed: false, children: [] },
            { id: 'n_offline', title: 'Offline Fallback', collapsed: false, children: [] },
          ],
        },
        {
          id: 'n_plat',
          title: 'Platforms',
          collapsed: false,
          children: [
            { id: 'n_web', title: 'Web Browser', collapsed: false, children: [] },
            { id: 'n_android', title: 'Android (Capacitor)', collapsed: false, children: [] },
          ],
        },
      ],
    },
  };
}

// Serialize tree -> indented outline text (2 spaces per level)
export function treeToOutline(node, depth = 0) {
  if (!node) return '';
  const indent = '  '.repeat(depth);
  const line = `${indent}${node.title}`;
  if (!node.children || node.children.length === 0) return line;
  return [line, ...node.children.map((c) => treeToOutline(c, depth + 1))].join('\n');
}

// Parse indented outline text -> tree, preserving existing IDs and collapsed states by position/title
export function outlineToTree(text, existingRoot = null) {
  const rawLines = text.replace(/\r\n/g, '\n').split('\n');
  const lines = rawLines
    .map((raw) => {
      // Treat tab as 2 spaces, ignore leading bullet markers (- , * ) cleanly
      const expanded = raw.replace(/\t/g, '  ');
      const match = expanded.match(/^(\s*)(?:[-*•]\s+)?(.*)$/);
      const spaces = match ? match[1].length : 0;
      const title = match ? match[2].trimEnd() : '';
      return { spaces, title };
    })
    .filter((item) => item.title.trim().length > 0);

  if (lines.length === 0) {
    return existingRoot
      ? { ...existingRoot, title: 'Untitled Topic', children: [] }
      : createNode('Untitled Topic');
  }

  // Index existing nodes by depth+index path and by title queue for smooth ID preservation
  const idByPath = new Map();
  const collapsedById = new Map();
  const indexExisting = (node, path) => {
    if (!node) return;
    idByPath.set(path, node.id);
    if (node.collapsed) collapsedById.set(node.id, true);
    (node.children || []).forEach((child, i) => indexExisting(child, `${path}.${i}`));
  };
  indexExisting(existingRoot, '0');

  // Normalize indentation levels using a stack of raw space counts
  const rootItem = lines[0];
  const rootId = existingRoot?.id || createId();
  const root = {
    id: rootId,
    title: rootItem.title.trim(),
    collapsed: false,
    children: [],
  };

  // Stack holds { node, spaces, path }
  const stack = [{ node: root, spaces: rootItem.spaces, path: '0' }];

  for (let i = 1; i < lines.length; i++) {
    const { spaces, title } = lines[i];
    // Pop until top of stack is strictly less indented than current line
    while (stack.length > 1 && spaces <= stack[stack.length - 1].spaces) {
      stack.pop();
    }
    const parentEntry = stack[stack.length - 1];
    const childIndex = parentEntry.node.children.length;
    const path = `${parentEntry.path}.${childIndex}`;
    const id = idByPath.get(path) || createId();
    const newNode = {
      id,
      title: title.trim(),
      collapsed: collapsedById.get(id) || false,
      children: [],
    };
    parentEntry.node.children.push(newNode);
    stack.push({ node: newNode, spaces, path });
  }

  return root;
}

// Pure immutable tree helpers
export function findNode(root, targetId) {
  if (!root) return null;
  if (root.id === targetId) return root;
  for (const child of root.children || []) {
    const found = findNode(child, targetId);
    if (found) return found;
  }
  return null;
}

export function findParent(root, targetId, parent = null) {
  if (!root) return null;
  if (root.id === targetId) return parent;
  for (const child of root.children || []) {
    const found = findParent(child, targetId, root);
    if (found) return found;
  }
  return null;
}

export function updateNodeById(root, targetId, updater) {
  if (!root) return root;
  if (root.id === targetId) {
    return updater(root);
  }
  const children = root.children || [];
  let changed = false;
  const nextChildren = children.map((child) => {
    const next = updateNodeById(child, targetId, updater);
    if (next !== child) changed = true;
    return next;
  });
  return changed ? { ...root, children: nextChildren } : root;
}

export function addChildNode(root, parentId, title = 'New Subtopic') {
  const child = createNode(title);
  const nextRoot = updateNodeById(root, parentId, (node) => ({
    ...node,
    collapsed: false,
    children: [...(node.children || []), child],
  }));
  return { nextRoot, newNodeId: child.id };
}

export function addSiblingNode(root, targetId, title = 'New Subtopic') {
  const parent = findParent(root, targetId);
  if (!parent) return addChildNode(root, root.id, title);
  const sibling = createNode(title);
  const nextRoot = updateNodeById(root, parent.id, (node) => {
    const idx = node.children.findIndex((c) => c.id === targetId);
    const nextChildren = [...node.children];
    nextChildren.splice(idx + 1, 0, sibling);
    return { ...node, children: nextChildren };
  });
  return { nextRoot, newNodeId: sibling.id };
}

export function deleteNodeById(root, targetId) {
  if (!root || root.id === targetId) return root;
  const children = root.children || [];
  const filtered = children
    .filter((c) => c.id !== targetId)
    .map((c) => deleteNodeById(c, targetId));
  return { ...root, children: filtered };
}

export function countNodes(node) {
  if (!node) return 0;
  return 1 + (node.children || []).reduce((sum, c) => sum + countNodes(c), 0);
}

export function getTreeDepth(node) {
  if (!node || !node.children || node.children.length === 0) return 1;
  return 1 + Math.max(...node.children.map(getTreeDepth));
}

// Compute a clean tree layout (horizontal left->right OR vertical top->bottom)
export function computeTreeLayout(root, options = {}) {
  const {
    orientation = 'horizontal',
    expandedIds = null,
    nodeWidth = 200,
    rootWidth = 230,
    nodeHeight = 46,
    horizontalGap = 72,
    verticalGap = 18,
    siblingGapX = 24,
    levelGapY = 64,
  } = options;

  const nodes = [];
  const edges = [];

  if (!root) return { nodes, edges, bounds: { minX: 0, minY: 0, maxX: 0, maxY: 0, width: 0, height: 0 } };

  // Estimate width & height dynamically; oversized titles stay compact until expanded
  const measureBox = (node, depth) => {
    const base = depth === 0 ? rootWidth : nodeWidth;
    const minW = depth === 0 ? 180 : 120;
    const compactMax = base + 40;
    const fullNeeded = Math.max(minW, node.title.length * 8.4 + 44);
    const isTruncated = fullNeeded > compactMax;
    const isExpanded = Boolean(expandedIds && expandedIds.has(node.id));

    if (isExpanded) {
      const expandedW = Math.min(540, Math.max(compactMax, fullNeeded));
      const charsPerLine = Math.max(18, Math.floor((expandedW - 36) / 8.2));
      const lines = Math.max(1, Math.ceil(node.title.length / charsPerLine));
      const expandedH = Math.max(nodeHeight, lines * 20 + 24);
      return { width: expandedW, height: expandedH, isTruncated, isExpanded: true };
    }

    const width = Math.max(minW, Math.min(compactMax, fullNeeded));
    return { width, height: nodeHeight, isTruncated, isExpanded: false };
  };

  if (orientation === 'vertical') {
    const subtreeWidth = new Map();
    const calcWidth = (node, depth) => {
      const { width: w } = measureBox(node, depth);
      if (node.collapsed || !node.children || node.children.length === 0) {
        subtreeWidth.set(node.id, w);
        return w;
      }
      const childrenTotal = node.children.reduce((sum, c, idx) => {
        return sum + calcWidth(c, depth + 1) + (idx > 0 ? siblingGapX : 0);
      }, 0);
      const total = Math.max(w, childrenTotal);
      subtreeWidth.set(node.id, total);
      return total;
    };
    calcWidth(root, 0);

    const placeVertical = (node, leftX, y, depth, color) => {
      const { width, height, isTruncated, isExpanded } = measureBox(node, depth);
      const subW = subtreeWidth.get(node.id) || width;
      const x = leftX + subW / 2 - width / 2;
      const childCount = node.children ? node.children.length : 0;

      nodes.push({
        id: node.id,
        title: node.title,
        depth,
        x,
        y,
        width,
        height,
        isTruncated,
        isExpanded,
        collapsed: !!node.collapsed,
        childCount,
        color,
      });

      if (!node.collapsed && childCount > 0) {
        const childrenTotal = node.children.reduce((sum, c, idx) => {
          return sum + subtreeWidth.get(c.id) + (idx > 0 ? siblingGapX : 0);
        }, 0);
        let cursorX = leftX + (subW - childrenTotal) / 2;
        const nextY = y + height + levelGapY;

        node.children.forEach((child, idx) => {
          const branchColor = depth === 0 ? BRANCH_COLORS[idx % BRANCH_COLORS.length] : color;
          const childSubW = subtreeWidth.get(child.id);
          const { width: childW } = measureBox(child, depth + 1);
          const childX = cursorX + childSubW / 2 - childW / 2;

          edges.push({
            id: `${node.id}->${child.id}`,
            fromX: x + width / 2,
            fromY: y + height,
            toX: childX + childW / 2,
            toY: nextY,
            color: branchColor,
            depth: depth + 1,
          });

          placeVertical(child, cursorX, nextY, depth + 1, branchColor);
          cursorX += childSubW + siblingGapX;
        });
      }
    };

    placeVertical(root, 40, 40, 0, '#6366f1');
  } else {
    // Horizontal (left-to-right) layout
    const subtreeHeight = new Map();
    const calcHeight = (node, depth) => {
      const { height: nh } = measureBox(node, depth);
      if (node.collapsed || !node.children || node.children.length === 0) {
        subtreeHeight.set(node.id, nh);
        return nh;
      }
      const childrenTotal = node.children.reduce((sum, c, idx) => {
        return sum + calcHeight(c, depth + 1) + (idx > 0 ? verticalGap : 0);
      }, 0);
      const h = Math.max(nh, childrenTotal);
      subtreeHeight.set(node.id, h);
      return h;
    };
    calcHeight(root, 0);

    const place = (node, x, topY, depth, color) => {
      const { width, height, isTruncated, isExpanded } = measureBox(node, depth);
      const h = subtreeHeight.get(node.id) || height;
      const y = topY + h / 2 - height / 2;
      const childCount = node.children ? node.children.length : 0;

      nodes.push({
        id: node.id,
        title: node.title,
        depth,
        x,
        y,
        width,
        height,
        isTruncated,
        isExpanded,
        collapsed: !!node.collapsed,
        childCount,
        color,
      });

      if (!node.collapsed && childCount > 0) {
        const childrenTotal = node.children.reduce((sum, c, idx) => {
          return sum + subtreeHeight.get(c.id) + (idx > 0 ? verticalGap : 0);
        }, 0);
        let cursorY = topY + (h - childrenTotal) / 2;
        const nextX = x + width + horizontalGap;

        node.children.forEach((child, idx) => {
          const branchColor = depth === 0 ? BRANCH_COLORS[idx % BRANCH_COLORS.length] : color;
          const childSubH = subtreeHeight.get(child.id);
          const { height: childH } = measureBox(child, depth + 1);
          const childY = cursorY + childSubH / 2 - childH / 2;

          edges.push({
            id: `${node.id}->${child.id}`,
            fromX: x + width,
            fromY: y + height / 2,
            toX: nextX,
            toY: childY + childH / 2,
            color: branchColor,
            depth: depth + 1,
          });

          place(child, nextX, cursorY, depth + 1, branchColor);
          cursorY += childSubH + verticalGap;
        });
      }
    };

    place(root, 40, 40, 0, '#6366f1');
  }

  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;

  for (const n of nodes) {
    minX = Math.min(minX, n.x);
    minY = Math.min(minY, n.y);
    maxX = Math.max(maxX, n.x + n.width);
    maxY = Math.max(maxY, n.y + n.height);
  }

  return {
    nodes,
    edges,
    bounds: {
      minX,
      minY,
      maxX,
      maxY,
      width: maxX - minX,
      height: maxY - minY,
    },
  };
}
