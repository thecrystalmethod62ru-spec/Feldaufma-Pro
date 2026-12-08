# Independent Cloud Anchor diagnostic

The AR menu Mehr → Cloud-Diagnose runs explicit test hosting and resolving without writing any production route reference. Hosting sends ARCore environment features to Google with user confirmation and uses keyless authorization (365 day TTL). A test may attempt hosting even when ARCore reports INSUFFICIENT so that an actual service result can be observed; production gates are unchanged. Test IDs are stored separately and never used to transform project geometry. Results are not evidence of physical measurement accuracy.

Check ARCore API enabled, OAuth Android client package de.feldaufmass.pro, SHA-1 of actual signed APK, and Google Play Services for AR. Do not copy keys or credentials into source. OpenCV remains independent.

## Device observations and follow-up
Hosting succeeded twice; a resolve after reopening returned ERROR_NOT_AUTHORIZED. Another attempt timed out at the app's 60-second limit after successful hosting. These observations do not establish the underlying cause. The isolated probe now uses direct Future polling (no callback), labels the operation, reports elapsed seconds and network availability, and permits up to 120 seconds for hosting and 180 seconds for resolving. The limits are diagnostic, not Google service guarantees. Production hosting/resolve behavior and OpenCV are unchanged.
