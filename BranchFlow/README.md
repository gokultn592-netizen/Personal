# BranchFlow — Tree Mind Map (Web + Capacitor Mobile)

A clean, real-time mind mapping app built with **React + Vite + Capacitor** and optional **Supabase (Postgres + Realtime)** sync for you and Roshan.

## Features
- **Interactive Tree Canvas**: Click `+` to add subtopics, double-click to rename, collapse/expand branches, drag to pan, scroll/zoom, fit to screen.
- **Synced Outline Editor**: Type indented topics (2 spaces or `Tab`) and watch the tree update live — and vice versa.
- **Keyboard Shortcuts**:
  - `Tab`: Add subtopic to selected node
  - `Enter`: Add sibling topic
  - `F2`: Rename selected node
  - `Delete` / `Backspace`: Delete selected node
- **Multiple Mind Maps + Export/Import JSON**: Create, switch, delete, export, and import maps.
- **Light & Dark Theme**: Clean modern UI that adapts to desktop and mobile screens.
- **Supabase Live Sync (with Offline Local Fallback)**: Works immediately in `localStorage` even before you configure Supabase, and syncs live between browser & mobile once Supabase is added.

---

## 1. Run in the Browser

```bash
npm install
npm run dev
```

Open `http://localhost:5173`.

---

## 2. Connect Free Supabase (for You & Roshan)

1. Go to [supabase.com](https://supabase.com/) and create a free project.
2. Open **SQL Editor → New query**, paste this SQL, and click **Run**:

```sql
create table if not exists public.mind_maps (
  id text primary key,
  workspace_id text not null default 'roshan-shared-maps',
  title text not null,
  root jsonb not null,
  updated_at bigint not null,
  updated_by text not null default 'You'
);

alter table public.mind_maps enable row level security;

create policy "Allow shared workspace access"
  on public.mind_maps for all
  using (true)
  with check (true);

alter publication supabase_realtime add table public.mind_maps;
```

3. Go to **Project Settings → API** and copy your **Project URL** and **anon public key**.
4. Copy `.env.example` to `.env` in this folder and paste your values:

```env
VITE_SUPABASE_URL=https://your-project-id.supabase.co
VITE_SUPABASE_ANON_KEY=your-anon-key
VITE_WORKSPACE_ID=roshan-shared-maps
```

5. Restart `npm run dev` (or run `npm run cap:sync` for mobile). The status pill in the top bar will switch from **Local** to **Live**, and both you & Roshan will see updates immediately!

> Tip: Since only you and Roshan use this app, keeping a unique `VITE_WORKSPACE_ID` keeps your maps grouped together. For stricter security later, you can add Supabase Auth and restrict the RLS policy to your two user IDs.

---

## 3. Build as an Android Mobile App (Capacitor)

```bash
# Build web app, sync into Android, and open Android Studio
npm run cap:android
```

From Android Studio, plug in your phone (or use an emulator) and press **Run** (or **Build → Build Bundle(s) / APK(s) → Build APK(s)** to share the APK with Roshan!).

> Whenever you update the web code or `.env`, run `npm run cap:sync` to push the changes to the mobile app.
