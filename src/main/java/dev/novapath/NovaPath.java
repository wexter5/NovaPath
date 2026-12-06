package dev.novapath;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Common entry point. All gameplay lives on the client side; this class only
 * exposes shared constants and bootstraps the mod.
 */
@Mod(NovaPath.MOD_ID)
public final class NovaPath {
    public static final String MOD_ID = "novapath";
    public static final String NAME = "NovaPath";
    public static final String VERSION = "0.1.1-hotfix";
    public static final Logger LOG = LogUtils.getLogger();

    public NovaPath(IEventBus modBus, ModContainer container) {
        LOG.info("{} {} initialising for Minecraft 26.3", NAME, VERSION);
    }
}
