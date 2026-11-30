# Support

- **Can't add a space:** check that the phone can reach the server (same network, or HTTPS), that
  Local Network is allowed for Flightplan in Settings, and that the pairing code is fresh
  (`node src/main.ts pair`).
- **Agents can't connect:** the MCP address is `<server>/mcp`, with the header `Authorization: Bearer fpa_…`.
  A revoked agent gets 401.
- **Bugs and ideas:** open an issue at https://github.com/tianhaoz95/hejitech-apps/issues with "Flightplan" in the title.
