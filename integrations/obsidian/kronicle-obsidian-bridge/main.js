const { Plugin, PluginSettingTab, Setting, Modal, Notice } = require('obsidian');

const DEFAULT_SETTINGS = {
  apiBaseUrl: '',
  autoDiscover: true
};

function discoverLocalConnection() {
  try {
    const fs = require('fs');
    const os = require('os');
    const path = require('path');
    const home = process.env.KRONICLE_HOME || path.join(os.homedir(), '.kronicle');
    const connPath = path.join(home, 'runtime-connection.json');
    if (fs.existsSync(connPath)) {
      const parsed = JSON.parse(fs.readFileSync(connPath, 'utf8'));
      if (parsed && parsed.apiBaseUrl) {
        return {
          apiBaseUrl: String(parsed.apiBaseUrl).replace(/\/$/, ''),
          runtimeId: parsed.runtimeId ? String(parsed.runtimeId) : ''
        };
      }
    }
  } catch (_) {
    // Non-desktop or file absent; fall back to configured URL.
  }
  return null;
}

class KronicleSearchModal extends Modal {
  constructor(app, plugin) {
    super(app);
    this.plugin = plugin;
  }

  onOpen() {
    const { contentEl } = this;
    contentEl.empty();
    contentEl.createEl('h3', { text: 'Search Kronicle Personal Brain' });

    const input = contentEl.createEl('input', {
      type: 'text',
      placeholder: 'Ask your notes, voice memos, or synced docs...'
    });
    input.style.width = '100%';
    input.style.marginBottom = '8px';

    const resultsEl = contentEl.createDiv();

    const runSearch = async () => {
      const q = input.value.trim();
      if (!q) return;
      resultsEl.empty();
      resultsEl.setText('Searching...');
      try {
        const res = await this.plugin.apiRequest(`/api/kronicle/search?q=${encodeURIComponent(q)}&limit=8`);
        resultsEl.empty();
        if (!res.citations || res.citations.length === 0) {
          resultsEl.setText(res.summary || 'No matching entries.');
          return;
        }
        for (const c of res.citations) {
          const card = resultsEl.createDiv({ cls: 'kronicle-search-hit' });
          card.style.padding = '6px 0';
          card.style.borderBottom = '1px solid var(--background-modifier-border)';
          card.createEl('strong', { text: `${c.title} (${c.kind}, ${c.timestampLabel || ''})` });
          card.createEl('div', { text: c.excerpt || '' });
        }
      } catch (err) {
        resultsEl.setText(`Search failed: ${err.message}`);
      }
    };

    input.addEventListener('keydown', (evt) => {
      if (evt.key === 'Enter') {
        evt.preventDefault();
        void runSearch();
      }
    });
    const btn = contentEl.createEl('button', { text: 'Search' });
    btn.addEventListener('click', () => { void runSearch(); });
    input.focus();
  }
}

class KronicleSettingTab extends PluginSettingTab {
  constructor(app, plugin) {
    super(app, plugin);
    this.plugin = plugin;
  }

  display() {
    const { containerEl } = this;
    containerEl.empty();
    containerEl.createEl('h2', { text: 'Kronicle Personal Brain Bridge' });

    new Setting(containerEl)
      .setName('Auto-discover local Kronicle server')
      .setDesc('Read ~/.kronicle/runtime-connection.json written by any running kronicle chat/web/server session.')
      .addToggle((toggle) => toggle
        .setValue(this.plugin.settings.autoDiscover)
        .onChange(async (value) => {
          this.plugin.settings.autoDiscover = value;
          await this.plugin.saveSettings();
        }));

    new Setting(containerEl)
      .setName('Fallback API Base URL')
      .setDesc('Used when auto-discovery is off or no active connection file is found (e.g. http://127.0.0.1:9191).')
      .addText((text) => text
        .setPlaceholder('http://127.0.0.1:9191')
        .setValue(this.plugin.settings.apiBaseUrl)
        .onChange(async (value) => {
          this.plugin.settings.apiBaseUrl = value.trim().replace(/\/$/, '');
          await this.plugin.saveSettings();
        }));
  }
}

module.exports = class KronicleObsidianBridgePlugin extends Plugin {
  async onload() {
    this.settings = Object.assign({}, DEFAULT_SETTINGS, await this.loadData());
    this.addSettingTab(new KronicleSettingTab(this.app, this));

    this.addCommand({
      id: 'kronicle-capture-active-note',
      name: 'Kronicle: Send active note to Personal Brain',
      callback: async () => {
        const file = this.app.workspace.getActiveFile();
        if (!file) {
          new Notice('Kronicle: No active Markdown note');
          return;
        }
        const content = await this.app.vault.read(file);
        try {
          await this.apiRequest('/api/kronicle/entries/capture', {
            method: 'POST',
            body: JSON.stringify({
              title: file.basename,
              content,
              kind: 'note',
              trustLevel: 'synced',
              sourceRef: `obsidian:${file.path}`
            })
          });
          new Notice(`Kronicle: Saved "${file.basename}"`);
        } catch (err) {
          new Notice(`Kronicle capture failed: ${err.message}`);
        }
      }
    });

    this.addCommand({
      id: 'kronicle-append-daily',
      name: 'Kronicle: Append selection or active note title to Daily Chronicle',
      editorCallback: async (editor) => {
        const selected = editor.getSelection().trim();
        const file = this.app.workspace.getActiveFile();
        const bullet = selected || (file ? `Reviewed [[${file.basename}]]` : '');
        if (!bullet) {
          new Notice('Kronicle: Nothing selected to append');
          return;
        }
        try {
          await this.apiRequest('/api/kronicle/daily', {
            method: 'POST',
            body: JSON.stringify({ bullet })
          });
          new Notice('Kronicle: Appended to Daily Chronicle');
        } catch (err) {
          new Notice(`Kronicle daily append failed: ${err.message}`);
        }
      }
    });

    this.addCommand({
      id: 'kronicle-search-brain',
      name: 'Kronicle: Search Personal Brain',
      callback: () => {
        new KronicleSearchModal(this.app, this).open();
      }
    });
  }

  async saveSettings() {
    await this.saveData(this.settings);
  }

  resolveConnection() {
    if (this.settings.autoDiscover) {
      const discovered = discoverLocalConnection();
      if (discovered) return discovered;
    }
    const base = this.settings.apiBaseUrl || 'http://127.0.0.1:9191';
    return { apiBaseUrl: base.replace(/\/$/, ''), runtimeId: '' };
  }

  async apiRequest(path, init = {}) {
    const conn = this.resolveConnection();
    const headers = Object.assign({ 'Content-Type': 'application/json' }, init.headers || {});
    if (conn.runtimeId) {
      headers['X-Kronicle-Runtime-Id'] = conn.runtimeId;
    }
    const resp = await fetch(`${conn.apiBaseUrl}${path}`, Object.assign({}, init, { headers }));
    if (!resp.ok) {
      throw new Error(`HTTP ${resp.status} (${conn.apiBaseUrl})`);
    }
    return await resp.json();
  }
};
