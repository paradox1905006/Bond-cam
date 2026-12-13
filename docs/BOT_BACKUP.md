# Backup bot

Why: if the main group is banned or deleted, the files in it are gone. A second group filled by a bot you own survives that.

## How it works
- Your Telegram account (TDLib) uploads each recording to the main group, as before.
- The bot copies each uploaded message into the backup group with `copyMessage`. This happens on Telegram's servers: nothing is
  downloaded or uploaded again, and the bot's 50 MB upload limit does not apply.
- The backup group gets the same topic names as the main group. BondCam creates a topic through the bot when it first needs it, and
  "Create the main group's topics in the backup group" mirrors all existing topics at once (also topics you made by hand).
- The two history databases are separate files: `primary_db_*.json` (message ids in the main group) and `backup_db_*.json` (message
  ids in the backup group). Both are sent to both groups every day by your account (main group) and by the bot (backup group), with
  monthly and latest manifests. "Back up both databases now" sends a full snapshot.

## Setup
1. In Telegram, talk to @BotFather, create a bot, copy the token.
2. Add the bot to the main group (member is enough) and to the backup group as admin with the Manage topics right.
   Turn Topics on in both groups.
3. In BondCam: Settings, Telegram and backup, Groups and topics. Pick the main and backup groups. Then Settings, Backup bot:
   paste the token and Save (the screen then shows "Saved for @yourbot"), Check the bot and fix anything it lists, turn on
   "Use the bot to fill the backup group", and run the Full test (six steps). Under More options you can mirror all main-group topics
   into the backup group, or enter the backup group's ID (-100...) if your account is not a member of it.

## Restore
Settings, Backup and restore. Choose the database (both, main only, or backup only) and how far back, then Restore now.
After a ban, choose "Backup group database only". Your account must be a member of the group it reads; a bot cannot read history.

## Limits and behaviour
- The token is stored encrypted on the phone and only used for HTTPS calls to api.telegram.org. It is never logged.
- If the bot is rejected or lacks rights, BondCam raises a warning and uses your account for the backup copy instead.
- The bot's answer is the confirmation of a copy. BondCam cannot read the backup group back through a bot, so the usual
  "read the message back" check is skipped in bot mode.
- Message ids: the Bot API uses plain ids, TDLib uses ids shifted by 20 bits. BondCam converts at the bot boundary and stores TDLib-style ids.
- Not run against real Telegram in the authoring environment. Test with two small groups first.
