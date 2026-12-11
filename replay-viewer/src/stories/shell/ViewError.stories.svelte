<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import ViewError from "#lib/components/shell/ViewError.svelte";

	const { Story } = defineMeta({
		title: "Shell/ViewError",
		component: ViewError,
		parameters: {
			docs: {
				description: {
					component: "Said in place of the content of one view or panel that failed. The rest of the page stays usable."
				}
			}
		}
	});
</script>

<Story name="View" asChild>
	<ViewError />
</Story>

<Story name="Own words" asChild>
	<ViewError title="The packet could not be decoded" description="Choose another packet. The list is not affected." />
</Story>
