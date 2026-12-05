package com.etherstories.escore.hooks;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Optional mcMMO integration using its public experience API. */
public final class McMmoHook {
    private McMmoHook() {}
    public static Integer powerLevel(Player player) {
        var plugin=Bukkit.getPluginManager().getPlugin("mcMMO");
        if(plugin==null||!plugin.isEnabled())return null;
        try {
            Class<?> api=Class.forName("com.gmail.nossr50.api.ExperienceAPI",true,plugin.getClass().getClassLoader());
            Object level=api.getMethod("getPowerLevel",Player.class).invoke(null,player);
            return level instanceof Number n?Math.max(0,n.intValue()):null;
        }catch(ReflectiveOperationException|LinkageError ex){return null;}
    }
}
