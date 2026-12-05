package com.etherstories.escore.listeners;

import com.etherstories.escore.ES2UniPlugin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

public final class DistrictSurveyListener implements Listener {
    private final ES2UniPlugin plugin;
    public DistrictSurveyListener(ES2UniPlugin plugin){this.plugin=plugin;}
    private static NamespacedKey key(ES2UniPlugin plugin){return new NamespacedKey(plugin,"district_survey");}
    public static void give(Player p,ES2UniPlugin plugin){
        if(!p.hasPermission("es2uni.admin"))return;
        for(ItemStack item:p.getInventory().getContents())
            if(item!=null&&item.hasItemMeta()&&item.getItemMeta().getPersistentDataContainer().has(key(plugin),PersistentDataType.BYTE))return;
        ItemStack tool=new ItemStack(Material.BLAZE_ROD);var meta=tool.getItemMeta();
        meta.setDisplayName("§9地区测绘工具");
        meta.setLore(java.util.List.of("§7右键：添加顶点","§7左键：撤销顶点","§7潜行右键：闭合选区","§7潜行左键：清除选区"));
        meta.getPersistentDataContainer().set(key(plugin),PersistentDataType.BYTE,(byte)1);tool.setItemMeta(meta);
        if(!p.getInventory().addItem(tool).isEmpty())p.sendMessage("[地区] 背包空间不足");
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e){
        if(e.getHand()!=EquipmentSlot.HAND)return;
        var item=e.getItem();
        if(item==null||!item.hasItemMeta()||!item.getItemMeta().getPersistentDataContainer().has(key(plugin),PersistentDataType.BYTE))return;
        e.setCancelled(true);Player p=e.getPlayer();if(!p.hasPermission("es2uni.admin"))return;
        Action a=e.getAction();
        boolean right=a==Action.RIGHT_CLICK_BLOCK||a==Action.RIGHT_CLICK_AIR;
        boolean left=a==Action.LEFT_CLICK_BLOCK||a==Action.LEFT_CLICK_AIR;
        if(!right&&!left)return;
        var rm=plugin.getRegionManager();
        if(rm.draft(p)==null){p.sendMessage("[地区] 请先创建选区");return;}
        String op=right?(p.isSneaking()?"close":"add"):(p.isSneaking()?"clear":"undo");
        if(op.equals("add")&&e.getClickedBlock()==null)return;
        var l=e.getClickedBlock()==null?p.getLocation():e.getClickedBlock().getLocation();
        String error=rm.vertex(p,op,l.getBlockX(),l.getBlockZ());
        var d=rm.draft(p);
        p.sendActionBar(error!=null?error:"地区选区 / "+d.points().size()+" 顶点"+(d.closed()?" / 已闭合":""));
    }
    @EventHandler public void quit(PlayerQuitEvent e){plugin.getRegionManager().cancel(e.getPlayer());}
    @EventHandler public void changeWorld(PlayerChangedWorldEvent e){plugin.getRegionManager().cancel(e.getPlayer());}
}
