import { resumeSession } from "../auth";
import type { Api, Session } from "./types";

export * from "./types";
export const DEMO = import.meta.env.MODE === "demo";

export let api: Api;
export interface DemoControls { users: { username: string; role: string }[]; use(username: string): Session }
export let demoControls: DemoControls | null = null;

export async function start(): Promise<Session | null> {
  // MODE is a build-time constant, so the demo chunk is dropped from a normal build.
  if (import.meta.env.MODE === "demo") {
    const d = await import("./demo");
    api = d.demoApi;
    demoControls = { users: d.DEMO_USERS, use: d.useDemoUser };
    return d.useDemoUser(sessionStorage.getItem("demo-user") ?? "officer1");
  }
  api = (await import("./live")).liveApi;
  return resumeSession();
}
