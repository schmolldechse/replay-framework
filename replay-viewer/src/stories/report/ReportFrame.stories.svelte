<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import ReportFrame from "#lib/components/report/ReportFrame.svelte";
	import ReportLoading from "#lib/components/report/ReportLoading.svelte";
	import report from "#lib/fixtures/report.json";
	import session from "#lib/fixtures/session.json";
	import type { ReplayReport, SessionDump } from "#lib/model.ts";

	const intact = report as unknown as ReplayReport;
	const dump = session as unknown as SessionDump;
	const { Story } = defineMeta({
		title: "Report/ReportFrame",
		component: ReportFrame,
		parameters: {
			layout: "fullscreen",
			docs: {
				description: {
					component:
						"The frame around the views of a report and a session dump: what is open and the views. The views read their document from context."
				}
			}
		}
	});
</script>

<Story name="Open report" asChild>
	<ReportFrame documents={{ report: { name: "report.json", report: intact } }} id="d46fc04c">The view</ReportFrame>
</Story>

<Story name="Session dump only" asChild>
	<ReportFrame documents={{ session: { name: "session.json", session: dump } }} id="d46fc04c" current="playback">
		The view
	</ReportFrame>
</Story>

<Story name="Loading" asChild>
	<ReportLoading />
</Story>
