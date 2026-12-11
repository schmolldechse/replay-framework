# Views

The viewer opens a document from a link or a file and chooses its pages by
what the document is. [README](../README.md) lists the inputs.

## Reports

A report is a replay report (`report.json`) or a session report. Both are
described in [diagnostics](../../docs/diagnostics.md#report-content).

| View     | Content                                                                                                               |
| -------- | --------------------------------------------------------------------------------------------------------------------- |
| Overview | environment, limits, compatibility, tracks                                                                            |
| Timeline | frames or bytes over recording time by track kind and the tick time on the same axis; bursts are marked and zoomed to |
| Segments | slow and dense segments on a lane per track over recording time, and every segment in a sortable table                |
| Packets  | packet types of all tracks or one: how count and bytes divide, and every type with both and its average size          |
| Playback | for a session report: stalls, the position and what was buffered, and the values from storage to the viewer           |

Files that are opened never leave the browser. The viewer checks each document
against its schema before it shows it and names the first field that is
missing or wrong.

## Packet inspector

The link of an inspection session (`/inspect/<session>#k=<key>`) opens a page of its
own. The protocol and the access rules are described in
[diagnostics](../../docs/diagnostics.md#packet-inspector).

- **Filter.** The packet types to show, chosen in a searched field, one track
  at a time and a range of recording time, set with a slider or typed. Every
  change applies at once.
- **Packets.** Time, tick, name, disposition and size, loaded page by page.
  The search for a rare type continues on its own, shows its progress, can be
  stopped and asks before it goes on after 25 pages. The list holds at most
  5,000 packets.
- **Detail.** A packet unfolds under its row: metadata, the field tree with a
  search, and the bytes. A press on a value copies it. One packet can be copied
  as JSON; the list cannot be exported. A packet that cannot be decoded shows
  why.
- **End.** When a session ends, the page says why and keeps what it loaded.
  After a lost connection it offers to reconnect.
- The link stays in the address bar, so a reload connects again while the
  session lasts.

## Metadata editor

The link of an editing session (`/edit/<session>#k=<key>`) opens a page with three
areas, in one column on narrow screens. The flow and the rules of
confirmation are described in
[diagnostics](../../docs/diagnostics.md#editing-from-the-viewer).

- **Metadata.** Title, description and one field per registered key. Strings
  and numbers are typed, booleans and enumerations chosen, other types are
  edited as JSON. A value can be added or removed. Changed fields are marked
  and can be reset one by one. **Save** is active only while there is a change
  and nothing is wrong, and the browser asks before the page is left with
  edits that are not written.
- **Change.** The proposal with old and new values, and the
  `/replay edit apply <code>` command to copy. The page then waits and says
  what became of it.
- **History.** The revisions, newest first, loaded in pages. **Take into
  form** fills the form with a revision and saves nothing; values that cannot
  be read stay as they are.

Edits are never discarded. After a conflict, or when the server refuses a
proposal because the metadata changed, the page loads the current state, lays
the edits over it and marks the fields that changed on the server. When the
connection to the relay is lost, **Reconnect** also resumes waiting for an
open code. When the session ends, the form is locked but can still be copied
from.
