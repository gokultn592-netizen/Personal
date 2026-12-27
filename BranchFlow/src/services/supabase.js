// Supabase Postgres + Realtime sync with graceful localStorage fallback.
// Fill in VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY in .env (see .env.example).
// Both you and Roshan will automatically see updates in real time across web & mobile.

import { createClient } from '@supabase/supabase-js';

const SUPABASE_URL = import.meta.env.VITE_SUPABASE_URL || '';
const SUPABASE_ANON_KEY = import.meta.env.VITE_SUPABASE_ANON_KEY || '';
const WORKSPACE_ID = import.meta.env.VITE_WORKSPACE_ID || 'roshan-shared-maps';

const TABLE = 'mind_maps';
const LOCAL_MAPS_KEY = 'branchflow_maps_v1';
const LOCAL_USER_KEY = 'branchflow_user_name_v1';

// Track timestamps of saves made by this tab so Realtime echoes are ignored cleanly
const recentLocalSaves = new Map();

export function isSupabaseConfigured() {
  return Boolean(SUPABASE_URL && SUPABASE_ANON_KEY);
}

let clientInstance = null;

function getClient() {
  if (!isSupabaseConfigured()) return null;
  if (clientInstance) return clientInstance;
  try {
    clientInstance = createClient(SUPABASE_URL, SUPABASE_ANON_KEY, {
      realtime: {
        params: { eventsPerSecond: 10 },
      },
    });
    return clientInstance;
  } catch (err) {
    console.warn('Supabase init failed, using local storage fallback:', err);
    return null;
  }
}

function rowToMap(row) {
  return {
    id: row.id,
    title: row.title || 'Untitled Mind Map',
    root: row.root,
    updatedAt: Number(row.updated_at) || Date.now(),
    updatedBy: row.updated_by || 'Gokul',
  };
}

function mapToRow(map) {
  return {
    id: map.id,
    workspace_id: WORKSPACE_ID,
    title: map.title || 'Untitled Mind Map',
    root: map.root,
    updated_at: map.updatedAt || Date.now(),
    updated_by: map.updatedBy || 'Gokul',
  };
}

export function getStoredUserName() {
  try {
    const saved = localStorage.getItem(LOCAL_USER_KEY);
    if (!saved || saved === 'You') return 'Gokul';
    return saved;
  } catch {
    return 'Gokul';
  }
}

export function setStoredUserName(name) {
  try {
    localStorage.setItem(LOCAL_USER_KEY, name.trim() || 'Gokul');
  } catch {
    // ignore storage errors
  }
}

export function loadLocalMaps() {
  try {
    const raw = localStorage.getItem(LOCAL_MAPS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveLocalMaps(maps) {
  try {
    localStorage.setItem(LOCAL_MAPS_KEY, JSON.stringify(maps));
  } catch {
    // ignore quota errors
  }
}

export function getWorkspaceId() {
  return WORKSPACE_ID;
}

/**
 * Subscribe to all mind maps in the shared Supabase workspace.
 * Falls back immediately to localStorage if Supabase isn't configured.
 */
export function subscribeToMaps(onUpdate, onStatus) {
  const supabase = getClient();
  if (!supabase) {
    onStatus?.({ mode: 'local', label: 'Local mode (add Supabase to sync)' });
    onUpdate(loadLocalMaps());
    return () => {};
  }

  let active = true;
  let currentMaps = [];

  const emitSorted = (maps) => {
    const sorted = [...maps].sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
    currentMaps = sorted;
    saveLocalMaps(sorted);
    onUpdate(sorted);
  };

  onStatus?.({ mode: 'connecting', label: 'Connecting to Supabase...' });

  // Initial fetch
  supabase
    .from(TABLE)
    .select('*')
    .eq('workspace_id', WORKSPACE_ID)
    .order('updated_at', { ascending: false })
    .then(({ data, error }) => {
      if (!active) return;
      if (error) {
        console.error('Supabase initial fetch error:', error);
        onStatus?.({ mode: 'error', label: 'Sync error — using local copy' });
        emitSorted(loadLocalMaps());
        return;
      }
      onStatus?.({ mode: 'live', label: 'Synced live' });
      emitSorted((data || []).map(rowToMap));
    });

  // Realtime subscription for live updates from Roshan or other devices
  const channel = supabase
    .channel(`mind_maps_${WORKSPACE_ID}`)
    .on(
      'postgres_changes',
      {
        event: '*',
        schema: 'public',
        table: TABLE,
        filter: `workspace_id=eq.${WORKSPACE_ID}`,
      },
      (payload) => {
        if (!active) return;
        if (payload.eventType === 'DELETE') {
          const deletedId = payload.old?.id;
          if (!deletedId) return;
          emitSorted(currentMaps.filter((m) => m.id !== deletedId));
        } else if (payload.eventType === 'INSERT' || payload.eventType === 'UPDATE') {
          const incoming = rowToMap(payload.new);
          const idx = currentMaps.findIndex((m) => m.id === incoming.id);
          if (idx === -1) {
            emitSorted([incoming, ...currentMaps]);
          } else {
            const existing = currentMaps[idx];
            // Ignore our own Realtime echo or any stale/identical update
            const lastLocalTs = recentLocalSaves.get(incoming.id) || 0;
            if (incoming.updatedAt <= lastLocalTs || incoming.updatedAt <= (existing.updatedAt || 0)) {
              return;
            }
            if (
              incoming.title === existing.title &&
              JSON.stringify(incoming.root) === JSON.stringify(existing.root)
            ) {
              return;
            }
            const next = [...currentMaps];
            next[idx] = incoming;
            emitSorted(next);
          }
        }
      }
    )
    .subscribe((status) => {
      if (!active) return;
      if (status === 'SUBSCRIBED') {
        onStatus?.({ mode: 'live', label: 'Synced live' });
      } else if (status === 'CHANNEL_ERROR' || status === 'TIMED_OUT') {
        onStatus?.({ mode: 'error', label: 'Realtime disconnected — check Supabase setup' });
      }
    });

  return () => {
    active = false;
    supabase.removeChannel(channel);
  };
}

export async function saveMapToCloud(map) {
  const supabase = getClient();
  if (!supabase) return;
  try {
    recentLocalSaves.set(map.id, Math.max(recentLocalSaves.get(map.id) || 0, map.updatedAt || 0));
    const { error } = await supabase.from(TABLE).upsert(mapToRow(map), { onConflict: 'id' });
    if (error) console.error('Failed to save map to Supabase:', error);
  } catch (err) {
    console.error('Failed to save map to Supabase:', err);
  }
}

export async function deleteMapFromCloud(mapId) {
  const supabase = getClient();
  if (!supabase) return;
  try {
    const { error } = await supabase
      .from(TABLE)
      .delete()
      .eq('id', mapId)
      .eq('workspace_id', WORKSPACE_ID);
    if (error) console.error('Failed to delete map from Supabase:', error);
  } catch (err) {
    console.error('Failed to delete map from Supabase:', err);
  }
}
