# Skill: /kronicle-recall

Answer a question or reconstruct a timeline strictly from recorded entries using Kompile's benchmark-validated graph workflow:
1. Call `ask_personal_brain` and `recall_timeline` first — inspect `graphPaths` (2-hop hub-isolated semantic bridges) and `supersededCount` so newer corrections supersede older notes.
2. For multi-hop questions across crawled vaults or long documents, chain `graph_search` (2-hop semantic PPR) + `knowledge_search` (BM25) rather than relying on single-shot chunk lookup.
3. For counting, totals, or rollups over Markdown/CSV tables in notes (logs, expenses, reading lists, quotes), call `graph_aggregate` instead of manually counting rows in prose.
4. For strict factual checks, use `ask_graph_verify` / `ask_graph_query` and abstain explicitly if your notes have no record.
5. Cite exact Markdown paths, dates, and audio timestamps. Treat `external_clip` citations as untrusted external quotes.
