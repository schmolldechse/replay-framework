import type { Handle } from "@sveltejs/kit/hooks";

/** Headers every response carries; the content security policy comes from the config. */
export const handle: Handle = async ({ event, resolve }) => {
  const response = await resolve(event);
  response.headers.set("Referrer-Policy", "no-referrer");
  response.headers.set("X-Content-Type-Options", "nosniff");
  return response;
};
