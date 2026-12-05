# Anti-unsend (keep retracted messages)

**Patch name:** `Anti-unsend (keep retracted messages)` · **Default:** `ON` · **In-App Settings:** `Restart` (under **FEED & PRIVACY**)

Keeps 1-on-1 DM and Group Chat messages visible when the other person unsends them, while leaving your own local deletes completely unaffected.

## How it works

1. **1-on-1 DMs (`conversationsStateReducer`):** Your own local deletes are handled by `deleteMessage/start` (recording `pendingDeletions[uid]` and removing the message locally). Remote unsends arrive in `syncMessages` (`deletedMessageUids`) and execute two `splice` closures. Anti-unsend rewrites both closures to keep the message in place and optionally prepend `[unsent] ` to its `body` string (deduplicated via `startsWith`).
2. **Group Chats (SQLite `pageMessages` + row mapper):** Omits the `isNull(messages.deletedAt)` filter in the Drizzle query so soft-deleted rows remain in the message window, and updates the row mapper to prepend `[unsent] ` to `type === "text"` rows that carry a non-null `deletedAt`.

## Options

| Option | Type | Default | Apply | Description |
| :--- | :--- | :--- | :--- | :--- |
| `showUnsentBadge` / **Mark kept messages as [unsent]** | `Boolean` | `true` | Restart | Prepends `[unsent] ` to text messages the other person retracted |
