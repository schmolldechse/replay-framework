import type { Preview } from "@storybook/sveltekit";
import { themes } from "storybook/theming";
import "../src/app.css";

const preview: Preview = {
	parameters: {
		layout: "padded",
		docs: { theme: themes.dark },
		controls: { matchers: { color: /(background|color)$/i } }
	}
};

export default preview;
