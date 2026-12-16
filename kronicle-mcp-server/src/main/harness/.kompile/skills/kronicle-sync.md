# Skill: /kronicle-sync

Preview or sync personal integrations (Obsidian, Notion, Google, Email, Slack, Discord, Markdown folders):
1. Call `sync_brain_source` with `dryRun=true` first.
2. If credentials are not configured, direct the user to `/integrations` or `/#/integrations` (never ask for raw tokens in chat).
3. For a local Obsidian vault directory, offer direct Markdown import preserving `[[wikilinks]]` and `#tags`.
