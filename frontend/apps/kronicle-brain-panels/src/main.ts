import {
  BrainDashboard,
  BrainSearchAnswer,
  KronicleBrainClient,
  ModelsStatusSnapshot,
  NotebookSummary,
  OpenThread
} from '../../../packages/brain-api/src/index';

const client = new KronicleBrainClient();
let lastSearch: BrainSearchAnswer | null = null;
let lastQuery = '';

function esc(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

async function render(): Promise<void> {
  const root = document.getElementById('app');
  if (!root) return;

  let dashboard: BrainDashboard | null = null;
  let notebooks: NotebookSummary[] = [];
  let threads: OpenThread[] = [];
  let modelsStatus: ModelsStatusSnapshot | null = null;
  let errorMsg = '';

  try {
    const [d, nb, th, ms] = await Promise.all([
      client.getDashboard(),
      client.listNotebooks(),
      client.listOpenThreads(),
      client.getModelsStatus()
    ]);
    dashboard = d;
    notebooks = nb.notebooks;
    threads = th.openThreads;
    modelsStatus = ms;
  } catch (err) {
    errorMsg = err instanceof Error ? err.message : String(err);
  }

  root.innerHTML = `
    <div class="kronicle-shell">
      <div class="kronicle-header">
        <h1>Kronicle Personal Brain</h1>
        <button id="refresh-btn" class="secondary">Refresh</button>
      </div>
      ${errorMsg ? `<div class="panel-card"><strong>Waiting for Kronicle API:</strong> ${esc(errorMsg)}</div>` : ''}
      <div class="stats-row">
        <div class="stat-card"><div class="stat-val">${dashboard?.totalEntries ?? 0}</div><div class="stat-label">Entries</div></div>
        <div class="stat-card"><div class="stat-val">${dashboard?.inboxCount ?? 0}</div><div class="stat-label">Inbox</div></div>
        <div class="stat-card"><div class="stat-val">${dashboard?.linkCount ?? 0}</div><div class="stat-label">Graph Links</div></div>
        <div class="stat-card"><div class="stat-val">${dashboard?.openThreadCount ?? 0}</div><div class="stat-label">Open Threads</div></div>
      </div>

      <div class="panel-card">
        <h2>Search Personal Brain</h2>
        <div class="btn-row">
          <input id="search-input" value="${esc(lastQuery)}" placeholder="Search notes, voice transcripts, clips, and synced docs..." />
          <button id="search-btn">Search</button>
          <button id="sync-btn" class="secondary">Sync</button>
        </div>
        ${lastSearch ? `
          <div style="margin-top:8px;">
            <div><strong>${esc(lastSearch.status)}</strong> — ${esc(lastSearch.summary)}</div>
            <ul class="entry-list">
              ${(lastSearch.citations ?? []).map((c) => `
                <li class="entry-item">
                  <span class="pill">${esc(c.kind)}</span>
                  <strong>${esc(c.title)}</strong> <small>(${esc(c.timestampLabel)} · ${esc(c.trustLevel)})</small><br />
                  <span>${esc(c.excerpt)}</span>
                </li>
              `).join('')}
            </ul>
          </div>` : ''}
      </div>

      <div class="panel-card">
        <h2>Quick Capture &amp; Web Clip</h2>
        <input id="cap-title" placeholder="Optional title (or paste an http(s) URL to clip)" />
        <textarea id="cap-body" rows="3" placeholder="Write a note, thought, [[wikilink]], #tag, or - [ ] follow-up..."></textarea>
        <div class="btn-row">
          <button id="cap-note-btn">Save to Inbox</button>
          <button id="cap-daily-btn" class="secondary">Append to Daily Chronicle</button>
          <button id="clip-url-btn" class="secondary">Clip URL</button>
          <button id="garden-btn" class="secondary">Garden Inbox</button>
        </div>
      </div>

      <div class="panel-card">
        <h2>Starter Notebooks</h2>
        <div class="btn-row">
          ${notebooks.map((n) => `<button class="secondary load-nb" data-id="${esc(n.id)}">Load ${esc(n.displayName)}</button>`).join('')}
        </div>
      </div>

      <div class="panel-card">
        <h2>Recent Chronicle</h2>
        <ul class="entry-list">
          ${(dashboard?.recentEntries ?? []).map((e) => `
            <li class="entry-item">
              <span class="pill">${esc(e.kind)}</span>
              <strong>${esc(e.title)}</strong> <small>(${esc(e.date)})</small><br />
              <span>${esc(e.preview)}</span>
            </li>
          `).join('') || '<li class="entry-item">No entries yet. Capture a note or load a starter notebook above.</li>'}
        </ul>
      </div>

      <div class="panel-card">
        <h2>Open Threads (${threads.length})</h2>
        <ul class="entry-list">
          ${threads.slice(0, 6).map((t) => `
            <li class="entry-item">
              <span class="pill">${esc(t.kind)}</span> ${esc(t.text)} <small>— ${esc(t.entryTitle)}</small>
            </li>
          `).join('') || '<li class="entry-item">No open threads.</li>'}
        </ul>
      </div>

      ${modelsStatus ? `
      <div class="panel-card">
        <h2>Local Model Slots</h2>
        <ul class="entry-list">
          ${modelsStatus.slots.map((s) => `
            <li class="entry-item">
              <span class="pill">${esc(s.state)}</span>
              <strong>${esc(s.slot)}:</strong> ${esc(s.selected)}
            </li>
          `).join('')}
        </ul>
        <small>Install or swap anytime with <code>${esc(modelsStatus.installHint)}</code></small>
      </div>` : ''}
    </div>
  `;

  document.getElementById('refresh-btn')?.addEventListener('click', () => { void render(); });
  document.getElementById('search-btn')?.addEventListener('click', async () => {
    const q = (document.getElementById('search-input') as HTMLInputElement | null)?.value?.trim() ?? '';
    if (!q) return;
    lastQuery = q;
    lastSearch = await client.searchBrain(q, 8);
    await render();
  });
  document.getElementById('sync-btn')?.addEventListener('click', async () => {
    await client.syncBrain();
    await render();
  });
  document.getElementById('clip-url-btn')?.addEventListener('click', async () => {
    const url = (document.getElementById('cap-title') as HTMLInputElement | null)?.value?.trim() ?? '';
    const comment = (document.getElementById('cap-body') as HTMLTextAreaElement | null)?.value?.trim() ?? '';
    if (!url.startsWith('http://') && !url.startsWith('https://')) return;
    await client.clipUrl(url, comment || undefined);
    await render();
  });
  document.getElementById('cap-note-btn')?.addEventListener('click', async () => {
    const title = (document.getElementById('cap-title') as HTMLInputElement | null)?.value ?? '';
    const content = (document.getElementById('cap-body') as HTMLTextAreaElement | null)?.value ?? '';
    if (!content.trim()) return;
    await client.captureNote({ title: title.trim() || undefined, content: content.trim() });
    await render();
  });
  document.getElementById('cap-daily-btn')?.addEventListener('click', async () => {
    const content = (document.getElementById('cap-body') as HTMLTextAreaElement | null)?.value ?? '';
    if (!content.trim()) return;
    await client.appendDailyLog(content.trim());
    await render();
  });
  document.getElementById('garden-btn')?.addEventListener('click', async () => {
    await client.gardenInbox(true);
    await render();
  });
  document.querySelectorAll<HTMLButtonElement>('.load-nb').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const id = btn.dataset.id;
      if (!id) return;
      await client.loadNotebook(id);
      await render();
    });
  });
}

if (typeof document !== 'undefined') {
  void render();
}
