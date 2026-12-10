# Development-only diagnostic bridge

The application repository is public. Do not upload phone data to it.
Create a separate **private** GitHub repository with Issues enabled and
authorize only the people who need the reports. Do not add a PAT to the APK.
The bridge runs on a trusted developer computer, not on Android; the
production APK contains no network uploader.

Prerequisites: Python 3, Android platform-tools (adb), GitHub CLI (gh),
`gh auth login`, and an installed debuggable APK with USB debugging
authorized. Wireless debugging is also possible when securely paired.
Never enable debugging on customer devices.

Preview only:
```sh
python tools/dev_diagnostic_bridge.py --repo OWNER/PRIVATE-REPO --dry-run
```

Automatic polling while the computer is running and the authorized phone
is connected:
```sh
python tools/dev_diagnostic_bridge.py --repo OWNER/PRIVATE-REPO --watch
```

The default interval is 15 minutes. Stop with Ctrl+C; close the private
repository's access or delete the reports when development is finished.
The script checks PRIVATE visibility before every transfer and stops
individual transfers on any failure. A successful upload is remembered
locally by digest; a lost response may cause a duplicate on a later check.
The device identifier is never uploaded. The bridge sends the last 256
allowlisted events and installed APK version only. No raw traces, images,
project names, coordinates, free text, credentials, or data from release
APKs. Review the dry run before enabling watch. Do not use the script on
devices or data without permission.

GitHub Actions test reports already remain accessible to the development
assistant via the GitHub connector. Phone reports are accessible after
the separate private repository has been configured and the connector
has been granted access. No automatic ingestion into a particular
ChatGPT chat is promised. A direct phone-to-server transport, optional
sanitized replay reports, and automated issue triage remain future work.
