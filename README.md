<p align="center">
  <img alt="Kronicle" src="docs/public/images/logo/kronicle-logo.jpg" width="200" style="border-radius: 20px;" />
</p>

<h1 align="center">Kronicle</h1>

<p align="center">
  <strong>Write It Down, Speak It Out, Never Lose What You Know</strong><br />
  A local-first recording and personal knowledge utility built on <a href="https://getkompile.github.io/kompile/">Kompile</a> — turning voice memos, quick notes, clippings, documents, and your existing vaults into a private, connected personal brain without rigid ontologies.
</p>

---

## Why Kronicle

- **Zero-friction capture:** Save quick thoughts, daily chronicle bullets, Whisper voice memos, meeting transcripts, web clips, and screenshots into plain Markdown without choosing complex categories first.
- **Lighter than Krucible:** Uses emergent `[[wikilinks]]`, `#tags`, `@people`, `#project/...` mentions, chronological timelines, and gentle background gardening instead of heavy SKU/ERP ontologies.
- **Flexible pre-included models:**
  - **Speech:** Whisper (`kompile-loader-audio` + `dictation`)
  - **Search embeddings:** Both compact/standard/large English BGE (`bge-small-en-v1.5`, `bge-base-en-v1.5`, `bge-large-en-v1.5`) and multilingual 8K `bge-m3`
  - **Reranker:** Optional `ms-marco-MiniLM-L-6-v2` / `L-12-v2`
  - **Vision / OCR:** Swappable slot (`active-multimodal-chat`, `smoldocling-256m`, `florence-2-base`/`large`, `smolvlm-instruct`, or custom local VLM)
  - **Chat / Synthesis:** Your existing AI accounts or offline local models
- **Personal integrations ready out of the box:** Obsidian vaults & NoteSync, Notion, Google (Drive, Gmail, Docs, Calendar), Email (IMAP), Slack, Discord, and local Markdown folders.
- **Correction-aware recall & source trust:** Built-in SQLite FTS5 BM25 indexing (`brain-index.sqlite`), `supersede_entry` correction chains that automatically promote newer decisions above outdated notes, and `author` / `synced` / `external_clip` trust labels to guard against untrusted clipped text.
- **21 bundled personal-brain MCP tools** + 6 `kronicle://` resources + 5 prompts, one-command `kronicle setup <claude-code|codex|cursor|all>` client wiring, isolated under `~/.kronicle` (never modifying `~/.kompile`).

## Quick Start (From Source)

```bash
# 1. Build & test the Java reactor + zero-Angular web panels + portable dist
./build-dist.sh any

# 2. Check local runtime & harness assets
./kronicle-mcp-server/kronicle doctor

# 3. Connect Claude Code, Codex, or Cursor in one command (reversible with --uninstall)
./kronicle-mcp-server/kronicle setup claude-code

# 4. Launch browser workspace or terminal chat
./kronicle-mcp-server/kronicle web --open-browser
./kronicle-mcp-server/kronicle chat

# 5. Or run standalone MCP server directly
./kronicle-mcp-server/kronicle server --transport stdio --port 0
```

## License

Copyright © 2026 Kompile Inc. Licensed under the [Apache License, Version 2.0](LICENSE).
