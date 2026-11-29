package net.plebmc.client.mods;

/**
 * This client's own identity, shown in its menus. Never another client's
 * name: Apollo channel ids are protocol identifiers only.
 */
public final class ClientInfo {

        public static final String NAME = "PlebMc";
        public static final String VERSION = net.plebmc.client.cosmetics.UpdateCheck.VERSION;

        /** True on the browser and Windows builds (Eaglercraft), false on Forge. */
        public static final boolean WEB = false;

        private ClientInfo() {
        }
}
