package dev.souls.smp.hook;

/**
 * Small lifecycle wrapper for optional plugin integrations. The hook classes
 * are only loaded after the other plugin has been found on the server.
 */
public interface PluginHook {
    void enable() throws Exception;

    void disable();
}
