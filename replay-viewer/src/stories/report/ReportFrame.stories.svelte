<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import ReportFrame from "#lib/components/report/ReportFrame.svelte";
	import ReportLoading from "#lib/components/report/ReportLoading.svelte";
	import report from "#lib/fixtures/report.json";
	import type { ReplayReport } from "#lib/model.ts";

	const intact = report as unknown as ReplayReport;
	const { Story } = defineMeta({
		title: "Report/ReportFrame",
		component: ReportFrame,
		parameters: {
			layout: "fullscreen",
			docs: {
				description: {
					component:
						"The frame around the views of a report: the replay id and the views. The views read the report from context."
				}
			}
		}
	});
</script>

<Story name="Open report" asChild>
	<ReportFrame documents={{ report: { name: "report.json", report: intact } }} id="d46fc04c">The view</ReportFrame>
</Story>

<Story name="Loading" asChild>
	<ReportLoading />
</Story>
