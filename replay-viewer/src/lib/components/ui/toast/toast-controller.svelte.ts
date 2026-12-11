import { untrack } from "svelte";
import { addToast, promiseMessage, updateToast } from "./helpers.ts";
import type { ToastController, ToastRecord } from "./types.ts";

/**
 * Holds the toasts of one page. Create it in a component, never in a module: the
 * server renders for several users.
 */
export function createToastController(): ToastController {
	let list = $state.raw<ToastRecord[]>([]);
	let added = 0;

	// Read untracked, so that an effect can call these without depending on them.
	const current = () => untrack(() => list);
	const find = (id: string) => current().find((record) => record.id === id);

	function dismiss(id: string): boolean {
		const record = find(id);
		if (!record || record.ending) return false;
		list = current().map((other) => (other === record ? { ...record, ending: true } : other));
		record.onClose?.();
		return true;
	}

	const controller: ToastController = {
		get toasts() {
			return list;
		},
		add(options) {
			const id = options.id ?? `toast-${++added}`;
			list = addToast(current(), options, id);
			return id;
		},
		update(id, update) {
			const next = updateToast(current(), id, update);
			if (next) list = next;
			return next !== undefined;
		},
		dismiss,
		dismissAll() {
			for (const record of current()) dismiss(record.id);
		},
		remove(id) {
			const record = find(id);
			if (!record) return false;
			list = current().filter((other) => other !== record);
			if (!record.ending) record.onClose?.();
			record.onRemove?.();
			return true;
		},
		promise(promise, options) {
			const loading = typeof options.loading === "string" ? { title: options.loading } : options.loading;
			const id = controller.add({ ...loading, variant: "loading" });
			// What belongs to loading does not belong to the result.
			const settle = (variant: "success" | "error", update: ReturnType<typeof promiseMessage>) => {
				if (find(id)?.ending !== false) return;
				controller.update(id, {
					description: undefined,
					action: undefined,
					duration: undefined,
					variant,
					...update
				});
			};
			promise.then(
				(value) => settle("success", promiseMessage(options.success, value)),
				(error: unknown) => settle("error", promiseMessage(options.error, error))
			);
			return promise;
		}
	};

	return controller;
}
