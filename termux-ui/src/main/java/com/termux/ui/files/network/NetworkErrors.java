package com.termux.ui.files.network;

/** Only known app-owned codes are surfaced. Server messages may contain sensitive data. */
public final class NetworkErrors {
    private static final String[] CODES = {
        "destination_exists",
        "outside_root",
        "protected_root",
        "invalid_name",
        "invalid_path",
        "invalid_smb_name",
        "link_not_followed",
        "publish_confirmation_required",
        "authentication_failed",
        "credentials_required",
        "saved_credentials_unavailable",
        "secure_storage_unavailable",
        "connection_config_unreadable",
        "connection_save_failed",
        "directory_unavailable",
        "directory_unavailable_or_link",
        "transfer_not_confirmed",
        "source_missing",
        "source_unreadable",
        "destination_inside_source",
        "directory_too_deep",
        "root_changed",
        "invalid_host_port",
        "invalid_share",
        "invalid_charset",
        "task_start_failed",
        "task_history_unreadable",
        "task_history_write_failed",
        "host_key_confirmation_required"
    };

    private NetworkErrors() {}

    public static String code(Throwable error) {
        for (Throwable at = error; at != null; at = at.getCause())
            for (String code : CODES) if (code.equals(at.getMessage())) return code;
        return "operation_failed_check_target";
    }
}
