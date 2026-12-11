<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import {
		SliderRange,
		SliderRoot,
		SliderThumb,
		SliderThumbLabel,
		SliderTick,
		SliderTickLabel
	} from "#lib/components/ui/slider/index.ts";

	const { Story } = defineMeta({
		title: "Components/Slider",
		component: SliderRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Chooses a number, or several, along a track. Drag a thumb or press on the track; the arrow keys move by a step, Page Up and Page Down by ten, Home and End to the ends. Every `SliderThumb` needs an `aria-label`."
				}
			}
		}
	});
</script>

<script lang="ts">
	const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;

	let one = $state(40);
	let range = $state([120, 390]);
	let committed = $state("");
	let uneven = $state(25);
	let crossing = $state([20, 70]);
	let mirrored = $state(30);
	let tall = $state([25, 70]);
</script>

<Story name="Range of time" asChild>
	<div class="column">
		<SliderRoot
			type="multiple"
			max={600}
			step={5}
			bind:value={range}
			onValueCommit={(next) => (committed = next.map(clock).join(" – "))}
		>
			<SliderRange />
			{#each ["From", "To"] as name, index (name)}
				<SliderThumb {index} aria-label={name} aria-valuetext={clock(range[index] ?? 0)} />
				<SliderThumbLabel {index}>{clock(range[index] ?? 0)}</SliderThumbLabel>
			{/each}
		</SliderRoot>
		<p>{range.map(clock).join(" – ")}{committed && ` · committed ${committed}`}</p>
	</div>
</Story>

<Story name="One value with ticks" asChild>
	<div class="column">
		<SliderRoot type="single" step={25} bind:value={one}>
			{#snippet children({ tickItems })}
				<SliderRange />
				<SliderThumb index={0} aria-label="Level" />
				<SliderThumbLabel index={0} />
				{#each tickItems as tick (tick.value)}
					<SliderTick index={tick.index} />
					<SliderTickLabel index={tick.index} />
				{/each}
			{/snippet}
		</SliderRoot>
		<p>{one}</p>
	</div>
</Story>

<Story name="Listed steps and exact positions" asChild>
	<div class="column">
		<SliderRoot type="single" step={[0, 10, 25, 50, 100]} thumbPositioning="exact" bind:value={uneven}>
			{#snippet children({ tickItems })}
				<SliderRange />
				<SliderThumb index={0} aria-label="Limit" />
				{#each tickItems as tick (tick.value)}
					<SliderTick index={tick.index} />
					<SliderTickLabel index={tick.index} />
				{/each}
			{/snippet}
		</SliderRoot>
		<p>{uneven}</p>
	</div>
</Story>

<Story name="Thumbs keep their names, and a track with padding" asChild>
	<div class="column">
		<SliderRoot type="multiple" autoSort={false} trackPadding={4} bind:value={crossing}>
			<SliderRange />
			<SliderThumb index={0} aria-label="First" />
			<SliderThumb index={1} aria-label="Second" />
			<SliderThumbLabel index={0} position="bottom" />
			<SliderThumbLabel index={1} position="bottom" />
		</SliderRoot>
		<p>{crossing.join(", ")}</p>
	</div>
</Story>

<Story name="Right to left, disabled and vertical" asChild>
	<div class="column">
		<SliderRoot type="single" dir="rtl" bind:value={mirrored}>
			<SliderRange />
			<SliderThumb index={0} aria-label="Right to left" />
			<SliderThumbLabel index={0} />
		</SliderRoot>
		<SliderRoot type="multiple" value={[20, 70]} disabled>
			<SliderRange />
			<SliderThumb index={0} aria-label="Disabled from" />
			<SliderThumb index={1} aria-label="Disabled to" />
		</SliderRoot>
		<div class="tall">
			<SliderRoot type="multiple" orientation="vertical" step={25} bind:value={tall}>
				{#snippet children({ tickItems })}
					<SliderRange />
					<SliderThumb index={0} aria-label="Low" />
					<SliderThumb index={1} aria-label="High" />
					<SliderThumbLabel index={0} />
					<SliderThumbLabel index={1} />
					{#each tickItems as tick (tick.value)}
						<SliderTick index={tick.index} />
						<SliderTickLabel index={tick.index} />
					{/each}
				{/snippet}
			</SliderRoot>
		</div>
	</div>
</Story>

<style>
	.column {
		display: grid;
		max-width: 22rem;
		gap: 32px;
		padding: 24px 8px;
	}

	.tall {
		height: 10rem;
		padding-left: 48px;
	}

	p {
		margin: 0;
		font-size: 0.8125rem;
	}
</style>
