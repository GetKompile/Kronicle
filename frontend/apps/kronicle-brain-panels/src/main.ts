import {
  BrainDashboard,
  KronicleBrainClient,
  NotebookSummary,
  OpenThread,
  SpinProfileSnapshot
} from '../../../packages/brain-api/src/index';

const client = new KronicleBrainClient();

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
  let profile: SpinProfileSnapshot | null = null;
  let errorMsg = '';

  try {
    const [d, nb, th, pr] = await Promise.all([
      client.getDashboard(),
      client.listNotebooks(),
      client.listOpenThreads(),
      client.getProfile()
    ]);
    dashboard = d;
    notebooks = nb.notebooks;
    threads = th.openThreads;
    profile = pr;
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
        <h2>Quick Capture</h2>
        <input id="cap-title" placeholder="Optional title (leave blank to auto-title)" />
        <textarea id="cap-body" rows="3" placeholder="Write a note, thought, [[wikilink]], #tag, or - [ ] follow-up..."></textarea>
        <div class="btn-row">
          <button id="cap-note-btn">Save to Inbox</button>
          <button id="cap-daily-btn" class="secondary">Append to Daily Chronicle</button>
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

      ${profile ? `
      <div class="panel-card">
        <h2>Flexible Model Slots</h2>
        <div class="entry-item">
          <strong>Speech:</strong> Whisper ·
          <strong>Embeddings:</strong> ${esc(profile.activeEmbeddingPreset)} (English small/base/large + BGE-M3) ·
          <strong>Vision/OCR:</strong> ${esc(profile.activeVisionOcrModel)}
        </div>
      </div>` : ''}
    </div>
  `;

  document.getElementById('refresh-btn')?.addEventListener('click', () => { void render(); });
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
