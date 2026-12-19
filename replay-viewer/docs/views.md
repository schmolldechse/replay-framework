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

The link of an editing session (`/edit/<session>#k=<key>`) opens the form with
the confirmation and the history in a column beside it, which stays in sight
while the form is scrolled. On a narrow screen the confirmation comes first,
with the form and the history behind two tabs. The flow and the rules of
confirmation are described in
[diagnostics](../../docs/diagnostics.md#editing-from-the-viewer).

- **Metadata.** Title, description and one field per registered key that has a
  value; **Add a value** lists the keys without one. A field follows the type
  of its key: text and numbers are typed, booleans are two keys, enumerations
  are chosen. Records, lists, maps and variants unfold into a tree in place,
  with items and entries to add and remove, and can be edited as JSON instead.
  A type the server cannot describe is edited as JSON. Changed fields and the
  changed parts of a tree are marked, and a field can be reset or its value
  removed. The bar at the lower edge counts the changed fields, discards them
  or saves them. **Save** is active only while there is a change and nothing is
  wrong. Leaving the page with edits that are not written asks first.
- **Confirmation.** The `/replay edit apply <code>` command to copy and every
  part that would change, with its old and new value. The page then waits and
  says what became of it.
- **History.** The revisions, newest first, loaded in pages, each with what it
  changed and, on request, its whole state. **Take into form** fills the form
  with a revision and saves nothing; values that cannot be read stay as they
  are.

Edits are never discarded. After a conflict, or when the server refuses a
proposal because the metadata changed, the page loads the current state, lays
the edits over it and marks the fields that changed on the server. When the
connection to the relay is lost, **Reconnect** also resumes waiting for an
open code. When the session ends, the form is locked but can still be copied
from.
