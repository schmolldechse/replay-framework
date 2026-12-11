<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { fn } from "storybook/test";
	import KeyForm from "#lib/components/start/KeyForm.svelte";

	const { Story } = defineMeta({
		title: "Start/KeyForm",
		component: KeyForm,
		args: { onkey: fn(), oncancel: fn() },
		parameters: {
			docs: {
				description: {
					component: "Asks for the key of an encrypted report. The field takes the focus; Escape cancels."
				}
			}
		}
	});
</script>

<Story name="Default" args={{ sealed: { name: "match-0412.replayreport" } }} />

<Story
	name="Wrong key"
	args={{ sealed: { name: "match-0412.replayreport", error: "That is not a report key: it has 43 characters." } }}
/>

<Story name="Long file name" args={{ sealed: { name: "d46fc04c-5a7e-4b1f-9c3a-2e8f0b6d1a95-copy.replayreport" } }} />
