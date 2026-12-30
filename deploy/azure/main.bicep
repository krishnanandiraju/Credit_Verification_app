// One container app holding the whole demo. Costs nothing while idle: scales to 0, no log workspace.
param location string = resourceGroup().location
param environmentName string = 'cvp-demo-env'
param identityName string = 'cvp-demo-pull'
param registry string
param tag string
param pageTag string
param dbHost string
param demoUser string = 'demo'
@secure()
param demoPassword string
@secure()
param dbOwnerPassword string
@secure()
param dbAppPassword string
@secure()
param masterKey string
@secure()
param keycloakAdminPassword string

var appName = 'cvp-demo'
var realms = 'http://localhost:8081/realms'
var certs = 'protocol/openid-connect/certs'

resource env 'Microsoft.App/managedEnvironments@2025-01-01' existing = { name: environmentName }
resource pull 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' existing = { name: identityName }

resource app 'Microsoft.App/containerApps@2025-01-01' = {
  name: appName
  location: location
  identity: { type: 'UserAssigned', userAssignedIdentities: { '${pull.id}': {} } }
  properties: {
    environmentId: env.id
    workloadProfileName: 'Consumption'
    configuration: {
      activeRevisionsMode: 'Single'
      ingress: { external: true, targetPort: 8090, transport: 'http', allowInsecure: false }
      registries: [ { server: registry, identity: pull.id } ]
      secrets: [
        { name: 'demo-password', value: demoPassword }
        { name: 'db-owner-password', value: dbOwnerPassword }
        { name: 'db-app-password', value: dbAppPassword }
        { name: 'master-key', value: masterKey }
        { name: 'keycloak-admin-password', value: keycloakAdminPassword }
      ]
    }
    template: {
      scale: {
        minReplicas: 0
        maxReplicas: 1
        cooldownPeriod: 1800
        rules: [ { name: 'http', http: { metadata: { concurrentRequests: '50' } } } ]
      }
      containers: [
        {
          name: 'keycloak'
          image: '${registry}/cvp-demo/keycloak:${tag}'
          resources: { cpu: json('1.0'), memory: '2Gi' }
          env: [
            { name: 'KC_BOOTSTRAP_ADMIN_USERNAME', value: 'admin' }
            { name: 'KC_BOOTSTRAP_ADMIN_PASSWORD', secretRef: 'keycloak-admin-password' }
          ]
        }
        {
          name: 'api'
          image: '${registry}/cvp-demo/api:${tag}'
          resources: { cpu: json('1.0'), memory: '2Gi' }
          env: [
            { name: 'CVP_DB_URL', value: 'jdbc:postgresql://${dbHost}:5432/cvp?sslmode=require' }
            { name: 'CVP_DB_APP_USER', value: 'cvp_app_login' }
            { name: 'CVP_DB_APP_PASSWORD', secretRef: 'db-app-password' }
            { name: 'CVP_DB_OWNER_USER', value: 'cvp_owner' }
            { name: 'CVP_DB_OWNER_PASSWORD', secretRef: 'db-owner-password' }
            { name: 'SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE', value: '5' }
            { name: 'CVP_SECURITY_REALMS_0_ISSUER', value: '${realms}/sucb' }
            { name: 'CVP_SECURITY_REALMS_0_JWKSETURI', value: '${realms}/sucb/${certs}' }
            { name: 'CVP_SECURITY_REALMS_1_ISSUER', value: '${realms}/consumer' }
            { name: 'CVP_SECURITY_REALMS_1_JWKSETURI', value: '${realms}/consumer/${certs}' }
            { name: 'CVP_SELF_SERVICE_ISSUER', value: '${realms}/consumer' }
            { name: 'CVP_PROVIDERS_SIMULATOR_URL', value: 'http://localhost:9090' }
            { name: 'CVP_DEV_MASTER_KEY', secretRef: 'master-key' }
          ]
          probes: [
            { type: 'Startup', httpGet: { path: '/actuator/health/liveness', port: 8080 }, initialDelaySeconds: 10, periodSeconds: 5, timeoutSeconds: 3, failureThreshold: 60 }
          ]
        }
        {
          name: 'provider-simulator'
          image: '${registry}/cvp-demo/simulator:${tag}'
          resources: { cpu: json('0.25'), memory: '0.5Gi' }
          env: [ { name: 'PUBLIC_URL', value: 'http://localhost:9090' } ]
        }
        {
          name: 'demo-page'
          image: '${registry}/cvp-demo/page:${pageTag}'
          resources: { cpu: json('0.25'), memory: '0.5Gi' }
          env: [
            { name: 'API_URL', value: 'http://localhost:8080' }
            { name: 'TOKEN_URL', value: '${realms}/sucb/protocol/openid-connect/token' }
            { name: 'PUBLIC_HOST', value: '${appName}.${env.properties.defaultDomain}' }
            { name: 'DEMO_USER', value: demoUser }
            { name: 'DEMO_PASSWORD', secretRef: 'demo-password' }
          ]
          probes: [
            { type: 'Startup', tcpSocket: { port: 8090 }, periodSeconds: 2, failureThreshold: 30 }
            { type: 'Readiness', tcpSocket: { port: 8090 }, periodSeconds: 5 }
            { type: 'Liveness', tcpSocket: { port: 8090 }, periodSeconds: 30 }
          ]
        }
      ]
    }
  }
}

output url string = 'https://${app.properties.configuration.ingress.fqdn}'
