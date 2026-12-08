package cn.sarskin.ChatSphere.api;

/**
 * Version of the addon API, kept separate from the mod version.
 *
 * Depend on a range of this number, not on the mod version. A release that leaves the API alone
 * then does not force every addon to rebuild. Major changes when an abstract method is added, a
 * signature changes or a type disappears. Minor changes when a new type or default method appears,
 * which an older addon can ignore.
 */
public final class ChatSphereApi {
    private ChatSphereApi() {}

    /** Version of the surface described by this jar. */
    public static final int VERSION = 1;

    /** Maven-style version string for metadata and bug reports, in the form major.minor.patch. */
    public static final String VERSION_STRING = "1.0.0";

    /** Entrypoint key addons declare in their mod metadata. */
    public static final String ENTRYPOINT_KEY = "chatsphere:addon";
}
