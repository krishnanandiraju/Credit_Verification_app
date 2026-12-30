import { resumeSession } from "../auth";
import { recall } from "../storage";
import type { Api, Session } from "./types";

export * from "./types";
export const DEMO = import.meta.env.MODE === "demo";

export let api: Api;
export interface DemoControls { users: { username: string; role: string }[]; use(username: string): Session; recordConsent(caseId: string): Promise<void>; reset(): void }
export let demoControls: DemoControls | null = null;

export async function start(): Promise<Session | null> {
  // MODE is a build-time constant, so the demo chunk is dropped from a normal build.
  if (import.meta.env.MODE === "demo") {
    const d = await import("./demo");
    await import("../demo-guide");
    api = d.demoApi;
    demoControls = { users: d.DEMO_USERS, use: d.useDemoUser, recordConsent: d.recordConsent, reset: d.resetDemo };
    return d.useDemoUser(recall("demo-user", true) ?? "officer1");
  }
  api = (await import("./live")).liveApi;
  return resumeSession();
}
