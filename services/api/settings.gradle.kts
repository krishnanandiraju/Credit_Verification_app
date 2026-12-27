rootProject.name = "cvp-api"

include(
    "platform-core",
    "app",
    "adapters:bureau-sandbox",
    "adapters:bureau-cibil",
    "adapters:kyc-sandbox",
    "adapters:aadhaar-sandbox",
    "adapters:aa-sandbox",
    "adapters:sms-sandbox",
    "adapters:kyc-protean",
    "adapters:aa-setu",
    "tools:provider-simulator",
)
