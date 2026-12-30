// Makes demo copies of the local sign-in realms: no authenticator app, fixed password, plus a client for the demo page.
import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const [from, to] = process.argv.slice(2);
for (const file of readdirSync(from).filter((f) => f.endsWith(".json"))) {
  const realm = JSON.parse(readFileSync(join(from, file), "utf8"));
  realm.displayName = realm.displayName.replace("LOCAL DEV", "DEMO");
  for (const action of realm.requiredActions ?? []) action.defaultAction = false;
  for (const user of realm.users) {
    user.requiredActions = [];
    user.credentials.forEach((c) => { c.temporary = false; });
    // Without these, sign-in stops to ask for them.
    user.firstName ??= "Demo";
    user.lastName ??= user.username;
    user.email ??= `${user.username}@example.test`;
    user.emailVerified = true;
  }
  const web = realm.clients.find((c) => c.clientId === "cvp-web");
  if (web) {
    realm.clients.push({
      ...web, clientId: "cvp-demo", name: "Demo page", standardFlowEnabled: false, directAccessGrantsEnabled: true,
      redirectUris: [], webOrigins: [], attributes: {},
    });
  }
  writeFileSync(join(to, file), JSON.stringify(realm, null, 2));
}
