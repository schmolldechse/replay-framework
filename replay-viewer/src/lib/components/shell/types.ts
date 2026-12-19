import type Play from "@lucide/svelte/icons/play";
import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes } from "svelte/elements";
import type { BadgeVariant } from "../ui/Badge.svelte";
import type { ButtonVariant } from "../ui/Button.svelte";

/** Any Lucide icon. */
export type ShellIcon = typeof Play;

export interface ShellView {
	label: string;
	icon: ShellIcon;
	href: string;
	/** Whether this is the view on the page. */
	current?: boolean;
}

export type ShellWidth = "default" | "wide";

export interface AppShellProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class"> {
	/** Where one is, such as "Diagnostics"; left out where no area applies. */
	area?: string;
	/** The views of what is open. They stay at the top while the page scrolls. */
	views?: ShellView[];
	/** `wide` is for the packet inspector. */
	width?: ShellWidth;
	/** What is open and how it is doing: `ShellFile` and `ShellStatus`. */
	context?: Snippet;
	/** What can be done with it: `ShellAction`. */
	actions?: Snippet;
	class?: ClassValue;
	children?: Snippet;
	ref?: HTMLDivElement | null;
}

export interface ShellFileProps {
	/** The full id or file name, as it is copied. */
	value: string;
	/** A shorter form to show instead. */
	short?: string;
	/** What the value names, such as "report". Left out on narrow screens when there are views. */
	kind?: string;
}

export interface ShellStatusProps {
	variant: BadgeVariant;
	/** On narrow screens with views only the icon is shown; the label is still read out. */
	label: string;
	/** Replaces the icon of the variant. */
	icon?: ShellIcon;
}

export interface ShellActionProps {
	/** On narrow screens only the icon is shown, and this is its name. */
	label: string;
	icon: ShellIcon;
	variant?: ButtonVariant;
	href?: string;
	onclick?: (event: MouseEvent) => void;
	disabled?: boolean;
	loading?: boolean;
	loadingLabel?: string;
}

export interface PageErrorProps {
	/** The HTTP status, shown very large. Without one the logo stands there. */
	status?: number;
	/** What could not be loaded, in the general sentence. */
	subject?: "page" | "report";
	/** Replaces the general sentence, where trying later would not help. */
	description?: string;
	/** Where one was, for the identity. */
	area?: string;
	/** The id the server logged an unexpected error with. */
	incident?: string;
	/** Whether "Try again" is offered; by default from status 500 on. */
	retry?: boolean;
}

export interface ViewErrorProps {
	title?: string;
	/** What to do now. */
	description?: string;
}
