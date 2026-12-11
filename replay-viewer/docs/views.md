# Views

The viewer opens a document from a link or a file and chooses its pages by
what the document is. [README](../README.md) lists the inputs.

## Reports

A report is a replay report (`report.json`) or a session report. Both are
described in [diagnostics](../../docs/diagnostics.md#report-content).

| View     | Content                                                                                                                             |
| -------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| Overview | environment, limits, compatibility, tracks                                                                                          |
| Timeline | frames, bytes and MSPT over recording time, per track, with the bursts marked; zoom from the whole replay to single ticks           |
| Segments | sortable table with frames, sizes, peak frames per tick and decode time; outliers are highlighted                                   |
| Packets  | histogram per track and per segment                                                                                                 |
| Playback | for a session report: buffering episodes on the timeline, segment residency over time (loads, evictions, reloads), windowed metrics |

Files that are opened never leave the browser. The viewer checks each document
against its schema before it shows it and names the first field that is
missing or wrong.

## Packet inspector

The link of an inspection session (`/inspect/<session>#k=<key>`) opens a page of its
own. The protocol and the access rules are described in
[diagnostics](../../docs/diagnostics.md#packet-inspector).

- **Filter.** One track at a time, a range of recording time and the packet
  types to show.
- **Packets.** Time, tick, name, disposition and size, loaded page by page.
  The search for a rare type continues on its own, shows its progress, can be
  stopped and asks before it goes on after 25 pages. The list holds at most
  5,000 packets.
- **Detail.** Metadata, the field tree with a search, and the bytes. One
  packet can be copied as JSON; the list cannot be exported. A packet that
  cannot be decoded shows why.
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
