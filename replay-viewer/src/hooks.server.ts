import type { Handle, HandleServerError } from "@sveltejs/kit/hooks";

/** Headers every response carries; the content security policy comes from the config. */
export const handle: Handle = async ({ event, resolve }) => {
	const response = await resolve(event);
	response.headers.set("Referrer-Policy", "no-referrer");
	response.headers.set("X-Content-Type-Options", "nosniff");
	return response;
};

/** An unexpected error is logged with an id that the error page shows, so that a report finds its log entry. */
export const handleError: HandleServerError = ({ error, kind }) => {
	if (kind !== "unknown") return;
	const incident = crypto.randomUUID();
	console.error(`Incident ${incident}:`, error);
	return { incident };
};
