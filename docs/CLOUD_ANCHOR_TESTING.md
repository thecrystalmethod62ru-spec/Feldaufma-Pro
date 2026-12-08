# Independent Cloud Anchor diagnostic

The AR menu Mehr → Cloud-Diagnose runs explicit test hosting and resolving without writing any production route reference. Hosting sends ARCore environment features to Google with user confirmation and uses keyless authorization (365 day TTL). A test may attempt hosting even when ARCore reports INSUFFICIENT so that an actual service result can be observed; production gates are unchanged. Test IDs are stored separately and never used to transform project geometry. Results are not evidence of physical measurement accuracy.

Check ARCore API enabled, OAuth Android client package de.feldaufmass.pro, SHA-1 of actual signed APK, and Google Play Services for AR. Do not copy keys or credentials into source. OpenCV remains independent.

## Device observations and follow-up
Hosting succeeded twice; a resolve after reopening returned ERROR_NOT_AUTHORIZED. Another attempt timed out at the app's 60-second limit after successful hosting. These observations do not establish the underlying cause. The isolated probe now uses direct Future polling (no callback), labels the operation, reports elapsed seconds and network availability, and permits up to 120 seconds for hosting and 180 seconds for resolving. The limits are diagnostic, not Google service guarantees. Production hosting/resolve behavior and OpenCV are unchanged.

After a direct resolve Future remained PENDING for 180 seconds, the isolated hosting probe was changed to create its anchor before scanning. It waits for three viewing directions separated by at least 15 degrees with sufficient feature-map quality, within 0.35–3 m and approximately 35 degrees of the camera optical axis. These are experimental application thresholds, not Google requirements. Failed scanning preserves the previous test ID. This is not a separate ARCore session; production behavior and OpenCV are unchanged.

Device observation: view counter stayed at 0/3 while Google returned INSUFFICIENT. The view counter now measures geometry independently, reports point-cloud diagnostics and allows the explicit diagnostic host request after three distinct views regardless of the quality label. This does not certify the quality of the map; production hosting still requires SUFFICIENT or GOOD.
