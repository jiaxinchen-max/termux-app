# Discover model IDs from the configured API

Agent connection settings read GET <normalized-base>/models using the entered key,
without requiring a model ID first. Saved connections refresh on opening settings;
new credentials refresh after focus leaves their fields or the model input opens.
Fetch models explicitly retries. Discovered IDs populate an autocomplete dropdown
and the editable model list; a sole returned model can fill an empty model field.
Lookup results remain unsaved until the user confirms the settings dialog.

Manual IDs and input survive unavailable, empty, malformed or failed endpoints.
A model list advertises IDs rather than proving chat/tool capabilities. Parsing
ignores empty/control IDs, deduplicates, and bounds the response and model count.

The implementation reuses Termux curl from the basic toolchain; it does not install
or start the optional pi engine for discovery, add an HTTP library, or loosen the
app's cleartext policy. Only the configured endpoint is queried, redirects and
curlrc are disabled, normal TLS checks remain enabled, and the supervised child
has deadlines/output bounds and is cancelled when inputs change or the dialog
closes. Credentials are sent over stdin rather than argv, environment or files;
HTTP/body failures do not echo a service's response or credentials into the UI.

A blank key reuses encrypted credentials only for the same normalized API base.
Changing the service requires entering its key, for both discovery and saving.
Asynchronous replies cannot overwrite new-input results after a generation change.
