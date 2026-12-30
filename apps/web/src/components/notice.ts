import { html, nothing } from "lit";
import { ApiError, EndpointMissing } from "../api";

/** Inline notification for errors. A missing endpoint is shown as a warning that names the endpoint. */
export function errorNotice(error: unknown) {
  if (!error) return nothing;
  const missing = error instanceof EndpointMissing;
  const text = error instanceof ApiError ? `${sentence(error.message)}${missing ? "" : ` (${error.code})`}` : "Something went wrong. Try again.";
  return html`<cds-inline-notification
    kind=${missing ? "warning" : "error"} low-contrast hide-close-button open
    title=${missing ? "Not connected yet." : "That did not work."} subtitle=${text}></cds-inline-notification>`;
}
const sentence = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** Success toast. The result is also visible on the page, so nothing is lost when it closes. */
export function toast(title: string, subtitle = ""): void {
  document.dispatchEvent(new CustomEvent("cvp-toast", { detail: { title, subtitle } }));
}
