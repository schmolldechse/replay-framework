<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import PageError from "#lib/components/shell/PageError.svelte";

	const { Story } = defineMeta({
		title: "Shell/PageError",
		component: PageError,
		parameters: {
			layout: "fullscreen",
			docs: {
				description: {
					component:
						'The one page for whatever could not be loaded. "Try again" reloads and is offered from status 500 on. Without a status the logo takes the place of the number.'
				}
			}
		}
	});
</script>

<Story name="Not found" asChild>
	<PageError status={404} />
</Story>

<Story name="Server error with incident" asChild>
	<PageError status={500} incident="9f2c41ab-5d6e-4f70-8a91-b2c3d4e5f607" />
</Story>

<Story name="Report" asChild>
	<PageError status={502} area="Diagnostics" subject="report" />
</Story>

<Story name="Link without a key" asChild>
	<PageError
		area="Diagnostics"
		subject="report"
		description="This link has no key. Open it as it was shared, including everything after the #."
	/>
</Story>
