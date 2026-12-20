package com.awesomeshot5051.easyfarms.client;

import com.awesomeshot5051.easyfarms.platform.Services;

/** Asks JEI whether its ingredient list is showing, without loading any JEI class when JEI is not installed. */
public final class JeiBridge {
    private JeiBridge() {
    }

    private static Boolean present;

    public static boolean listDisplayed() {
        if (present == null) present = Services.PLATFORM.isModLoaded("jei");
        if (!present) return false;
        try {
            return com.awesomeshot5051.easyfarms.compat.jei.EasyFarmsJeiPlugin.listDisplayed();
        } catch (Throwable t) {   // JEI present but its API changed: just do not shift
            present = false;
            return false;
        }
    }
}
