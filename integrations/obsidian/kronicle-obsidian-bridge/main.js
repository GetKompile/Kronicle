const { Plugin, Notice } = require('obsidian');

module.exports = class KronicleObsidianBridgePlugin extends Plugin {
  async onload() {
    this.apiBaseUrl = 'http://127.0.0.1:9191';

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
        const resp = await fetch(`${this.apiBaseUrl}/api/kronicle/entries/capture`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ title: file.basename, content, kind: 'note', sourceRef: `obsidian:${file.path}` })
        });
        if (!resp.ok) {
          new Notice(`Kronicle capture failed (${resp.status})`);
          return;
        }
        new Notice(`Kronicle: Saved "${file.basename}"`);
      }
    });
  }
};
