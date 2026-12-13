# Recover project close after the app loses a native owner

The Xiaomi 11 retained an active LinuxQtApp job after its native supervisor and
all old app processes disappeared. Missing supervisor.result kept recovery in
cancelling forever, so close always exhausted its 45-second deadline.

Allow cold-start recovery only when the current app is newer than the recorded
owner, that exact PID/birth is no longer live, and every live same-UID process
belongs to the new app tree. Preserve unverified independent/older processes.
Remove only recorded X11 inode identities, record a separate recovery audit,
and keep the job interrupted rather than claiming success or forging a native
reap receipt. Preserve the actual recovery failure in close timeout messages.
