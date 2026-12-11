<script lang="ts">
	// A report of a link: fetched through the server, which passes on the bytes
	// of the store, and opened here with the key of the link.
	import { openEnvelope } from "#lib/envelope.ts";
	import { parse } from "#lib/load.ts";
	import { getReport } from "#lib/reports/reports.remote.ts";
	import type { ViewId } from "#lib/views/navigation.ts";
	import Workbench from "./Workbench.svelte";

	let { id, key, view, suffix }: { id: string; key: string; view?: ViewId; suffix: string } = $props();

	const loaded = $derived(parse(`report ${id}`, await openEnvelope(await getReport(id), key)));
	const documents = $derived(
		loaded.kind === "report"
			? { report: { name: loaded.name, report: loaded.report } }
			: { session: { name: loaded.name, session: loaded.session } }
	);
</script>

<Workbench {documents} {view} base={`/report/${id}`} {suffix} />
