# Connecting AI Clients to Kronicle (MCP)

Kronicle exposes its 20 personal-brain tools, 6 `kronicle://` resources, and 5 prompts over standard **MCP (Model Context Protocol)** stdio transport:

```json
{
  "mcpServers": {
    "kronicle": {
      "command": "kronicle",
      "args": ["server", "--transport", "stdio", "--port", "0"]
    }
  }
}
```

Use `claude-code.mcp.json` as a drop-in starting point for Claude Code, Claude Desktop, Codex, Cursor, or OpenCode.
