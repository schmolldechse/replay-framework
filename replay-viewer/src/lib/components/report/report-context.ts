import { createContext } from "svelte";
import type { ReplayReport } from "../../model.ts";

/** The report of the page, as a function so that a view follows when another one is opened. */
export const [getReportContext, setReportContext] = createContext<() => ReplayReport>();
