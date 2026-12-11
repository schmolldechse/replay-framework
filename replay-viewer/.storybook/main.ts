import type { StorybookConfig } from "@storybook/sveltekit";

const config: StorybookConfig = {
	stories: ["../src/stories/**/*.stories.svelte"],
	addons: ["@storybook/addon-docs"],
	framework: "@storybook/sveltekit",
	core: { disableTelemetry: true }
};

export default config;
