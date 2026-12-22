// Links: /report/<id>, /inspect and /edit, each with #k=<key>. The key is in the
// fragment, which a browser never sends to a server.

const REPORT_ID = /^[A-Za-z0-9_-]{4,64}$/;
const KEY = /^#k=([A-Za-z0-9_-]{43})$/;

/** The route parameter that stands for the files opened in this browser. No stored report can have it. */
export const LOCAL_REPORT = "~local";

export const isReportId = (value: string): boolean => REPORT_ID.test(value);

/** The key of a link, from the fragment of its address, or `undefined` when there is none or it is malformed. */
export const keyOf = (hash: string): string | undefined => KEY.exec(hash)?.[1];
