import { createContext } from "svelte";
import type { ReplayReport, SessionDump } from "../../model.ts";

/** The report of the page, as a function so that a view follows when another one is opened. */
export const [getReportContext, setReportContext] = createContext<() => ReplayReport>();

/** The session dump of the page, and whether it is of the replay of the open report, if one is open. */
export const [getSessionContext, setSessionContext] = createContext<() => { session: SessionDump; replayMatches?: boolean }>();
