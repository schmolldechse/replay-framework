<script lang="ts">
	// The logo: an R whose stem breaks for a rewind chevron. Its size is the
	// consumer's to set; alone it names nothing, so words belong beside it.
</script>

<svg data-mark viewBox="0 0 100 128" aria-hidden="true">
	<path d="M14 10V38M14 90V118M32 10H54C74 10 88 22 88 38C88 54 74 66 54 66H48M58 82L88 118" />
	<path data-mark-chevron d="M40 40L14 64L40 88" />
</svg>

<style>
	svg {
		flex: none;
		fill: none;
		stroke: var(--ink);
		stroke-width: 12;
		stroke-linecap: round;
		stroke-linejoin: round;
	}

	[data-mark-chevron] {
		stroke: var(--accent);
		transition: translate 180ms ease;
	}

	@media (prefers-reduced-motion: reduce) {
		[data-mark-chevron] {
			transition: none;
		}
	}

	@media (forced-colors: active) {
		svg,
		[data-mark-chevron] {
			stroke: CanvasText;
		}
	}
</style>
