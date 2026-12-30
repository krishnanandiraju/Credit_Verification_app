# Removes the Azure demo. Asks before each part. Needs: az (signed in) and node.
#   powershell -ExecutionPolicy Bypass -File deploy\azure\demo-delete.ps1
$ErrorActionPreference = 'Stop'
# Names come from the .env file next to this script. It is not in git, because the repository is public.
$settings = Join-Path $PSScriptRoot '.env'
if (-not (Test-Path $settings)) { throw "Missing $settings. It needs the lines SUBSCRIPTION=, SHARED_GROUP=, SERVER=, REGISTRY= and SETUP_ACCOUNT=" }
$cfg = @{}
Get-Content $settings | Where-Object { $_ -match '^(\w+)=(.+)$' } | ForEach-Object { $k, $v = $_ -split '=', 2; $cfg[$k] = $v.Trim() }
foreach ($k in 'SUBSCRIPTION', 'SHARED_GROUP', 'SERVER', 'REGISTRY', 'SETUP_ACCOUNT') { if (-not $cfg[$k]) { throw "$k is missing in $settings" } }
$Group = 'rg-cvp-demo'
$Sub = $cfg.SUBSCRIPTION
$SharedGroup = $cfg.SHARED_GROUP   # holds the shared server and registry; never deleted here
$Server = $cfg.SERVER
$Registry = $cfg.REGISTRY

function Assert-Ok($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed. Nothing after this point was done." } }

# 1. Resource group
if ((az group exists --subscription $Sub -n $Group) -eq 'true') {
  Write-Host "In resource group ${Group}:"
  az resource list --subscription $Sub -g $Group --query "[].{name:name,type:type}" -o table
  if ((Read-Host "Type $Group to delete it and everything listed above") -ne $Group) { Write-Host 'Stopped. Nothing was deleted.'; exit 1 }
  # The demo's permission to read images lives on the shared registry, so it is removed separately.
  $principal = az identity show --subscription $Sub -g $Group -n cvp-demo-pull --query principalId -o tsv
  if ($LASTEXITCODE -eq 0 -and $principal) {
    $scope = "/subscriptions/$Sub/resourceGroups/$SharedGroup/providers/Microsoft.ContainerRegistry/registries/$Registry"
    az role assignment delete --subscription $Sub --assignee $principal --role AcrPull --scope $scope
    Assert-Ok 'Removing the registry permission'
  }
  az group delete --subscription $Sub -n $Group --yes
  Assert-Ok "Deleting $Group"
  Write-Host "$Group deleted."
} else { Write-Host "$Group is already gone." }

# 2. Database and roles
Write-Host "`nThe database cvp and roles cvp_owner, cvp_app and cvp_app_login are on $Server. Its other databases are not touched."
Write-Host 'To drop them, you are made an Entra admin of the server for a moment, unless you already are one.'
Write-Host "Sign in as the account that set up the demo ($($cfg.SETUP_ACCOUNT)): only it may drop these roles."
if ((Read-Host 'Type cvp to drop the database and its three roles for good') -eq 'cvp') {
  $me = az ad signed-in-user show --query '{id:id,upn:userPrincipalName}' -o json | ConvertFrom-Json
  Assert-Ok 'Reading your account'
  $pg = @('--subscription', $Sub, '-g', $SharedGroup, '-s', $Server)
  $admins = @(az postgres flexible-server microsoft-entra-admin list @pg --query '[].objectId' -o tsv)
  Assert-Ok 'Listing server admins'
  $added = $admins -notcontains $me.id
  $dir = Join-Path $env:TEMP ("cvp-delete-" + [guid]::NewGuid())
  New-Item -ItemType Directory $dir | Out-Null
  try {
    if ($added) { az postgres flexible-server microsoft-entra-admin create @pg -u $me.upn -i $me.id -t User -o none; Assert-Ok 'Adding you as admin' }
    @'
import pg from "pg";
const c = new pg.Client({ host: process.env.H, database: "postgres", user: process.env.U, password: process.env.T, ssl: { rejectUnauthorized: true } });
await c.connect();
const has = async (sql) => (await c.query(sql)).rowCount > 0;
const owner = await has("SELECT 1 FROM pg_roles WHERE rolname='cvp_owner'");
if (owner) await c.query("GRANT cvp_owner TO CURRENT_USER WITH INHERIT TRUE, SET TRUE");
await c.query("DROP DATABASE IF EXISTS cvp WITH (FORCE)");
for (const r of ["cvp_app_login", "cvp_app", "cvp_owner"]) await c.query(`DROP ROLE IF EXISTS ${r}`);
await c.end();
console.log("Database cvp and its three roles are gone.");
'@ | Out-File -Encoding ascii (Join-Path $dir 'drop.mjs')
    Push-Location $dir
    try {
      npm install --silent --no-save --no-package-lock pg@8; Assert-Ok 'Installing the database client'
      $env:H = "$Server.postgres.database.azure.com"; $env:U = $me.upn
      $env:T = az account get-access-token --subscription $Sub --resource-type oss-rdbms --query accessToken -o tsv
      node drop.mjs; Assert-Ok 'Dropping the database'
    } finally { Pop-Location; Remove-Item Env:H, Env:U, Env:T -ErrorAction SilentlyContinue }
  } finally {
    Remove-Item -Recurse -Force $dir
    # Setup added this account as admin. It can be removed only once the roles it created are gone.
    if ($added -or (Read-Host "Remove $($me.upn) as Entra admin of ${Server}? The demo setup added it. y/n") -eq 'y') {
      az postgres flexible-server microsoft-entra-admin delete @pg -i $me.id --yes
      if ($LASTEXITCODE -ne 0) { Write-Warning "You are still an Entra admin of $Server. Remove yourself in the portal, under Authentication." }
    }
  }
} else { Write-Host 'Database and roles kept.' }

# 3. Images
if ((Read-Host "`nDelete the demo's images (cvp-demo/*) from registry ${Registry}? y/n") -eq 'y') {
  foreach ($i in 'keycloak', 'api', 'simulator', 'page') { az acr repository delete --subscription $Sub -n $Registry --repository "cvp-demo/$i" --yes -o none }
}
