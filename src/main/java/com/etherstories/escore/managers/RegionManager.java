package com.etherstories.escore.managers;

import com.etherstories.escore.ES2UniPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import com.etherstories.escore.managers.DistrictPolygon.Point;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class RegionManager {

    public enum RegionType { DISTRICT, TERRITORY }

    public record Region(
            String id, String name, String world,
            RegionType type, UUID owner,
            int x1, int z1, int x2, int z2,
            int spawnX, int spawnY, int spawnZ, boolean visible,
            List<Point> vertices,float yaw,float pitch) {
        public Region { vertices=List.copyOf(vertices); }
        public Region(String id,String name,String world,RegionType type,UUID owner,int x1,int z1,int x2,int z2,int spawnX,int spawnY,int spawnZ,boolean visible){
            this(id,name,world,type,owner,x1,z1,x2,z2,spawnX,spawnY,spawnZ,visible,List.of(),0,0);
        }

        static final int UNSET = Integer.MIN_VALUE;

        public boolean contains(String w, int x, int z) {
            return world.equals(w)
                    && x >= Math.min(x1, x2) && x <= Math.max(x1, x2)
                    && z >= Math.min(z1, z2) && z <= Math.max(z1, z2)
                    && (vertices.isEmpty()||DistrictPolygon.contains(vertices,x,z));
        }

        public long area() {
            return vertices.isEmpty()?(Math.abs((long)x2-x1)+1)*(Math.abs((long)z2-z1)+1):Math.max(1,(DistrictPolygon.twiceArea(vertices)+1)/2);
        }

        public int centerX() { return (x1 + x2) / 2; }
        public int centerZ() { return (z1 + z2) / 2; }

        public boolean hasSpawn() { return spawnX != UNSET && spawnZ != UNSET; }

        public int tpX() { return hasSpawn() ? spawnX : centerX(); }
        public int tpZ() { return hasSpawn() ? spawnZ : centerZ(); }

        public Location teleportLoc(World w) {
            int x = tpX();
            int z = tpZ();
            int y = type==RegionType.DISTRICT ? (hasSpawn()?spawnY:w.getHighestBlockYAt(x,z)+1) : (spawnY>0?spawnY:w.getHighestBlockYAt(x,z)+1);
            return new Location(w, x + 0.5, y, z + 0.5,yaw,pitch);
        }

        public Region withVisible(boolean v) {
            return new Region(id, name, world, type, owner, x1, z1, x2, z2, spawnX, spawnY, spawnZ, v,vertices,yaw,pitch);
        }

        public Region withSpawn(int x, int y, int z) {
            return new Region(id, name, world, type, owner, x1, z1, x2, z2, x, y, z, visible,vertices,yaw,pitch);
        }
    }

    public record RegionResult(Region district, Region territory) {
        public String format(String separator) {
            if (district == null && territory == null) return null;
            if (district != null && territory != null)
                return district.name() + separator + territory.name();
            return district != null ? district.name() : territory.name();
        }
    }

    private final ES2UniPlugin      plugin;
    private final File              dataFile;
    private final List<Region>      regions  = new ArrayList<>();
    private boolean loadFailed;
    private final Map<UUID, int[]>  pos1     = new HashMap<>();
    private final Map<UUID, int[]>  pos2     = new HashMap<>();
    private final Map<UUID, String> posWorld = new HashMap<>();

    public record Draft(String world,String target,List<Point> points,boolean closed,int y) {
        public Draft { points=List.copyOf(points); }
    }
    private final Map<UUID,Draft> drafts=new HashMap<>();
    private final Map<UUID,Region> editBase=new HashMap<>();
    public Draft draft(Player p){return p.hasPermission("es2uni.admin")?drafts.get(p.getUniqueId()):null;}
    public Region district(String id){
        return getDistricts().stream().filter(r->r.id.equals(id)||r.name.equalsIgnoreCase(id)).findFirst().orElse(null);
    }
    public String begin(Player p,String target){
        if(!p.hasPermission("es2uni.admin"))return "权限不足";
        Region r=target.isBlank()?null:district(target);
        if(!target.isBlank()&&r==null)return "地区不存在";
        List<Point> points=r==null?List.of():outline(r);
        if(r!=null&&!p.getWorld().getName().equals(r.world))return "请进入地区所在世界";
        editBase.remove(p.getUniqueId());if(r!=null)editBase.put(p.getUniqueId(),r);
        drafts.put(p.getUniqueId(),new Draft(p.getWorld().getName(),r==null?"":r.id,points,r!=null,p.getLocation().getBlockY()));
        updateDraft(p);return null;
    }
    public List<Point> outline(Region r){
        if(!r.vertices.isEmpty())return r.vertices;
        int x=Math.min(r.x1,r.x2),z=Math.min(r.z1,r.z2),xx=Math.max(r.x1,r.x2),zz=Math.max(r.z1,r.z2);
        return List.of(new Point(x,z),new Point(xx,z),new Point(xx,zz),new Point(x,zz));
    }
    public String vertex(Player p,String action,int x,int z){
        if(!p.hasPermission("es2uni.admin"))return "权限不足";
        Draft d=draft(p);if(d==null)return "请先创建选区";
        if(!d.world.equals(p.getWorld().getName()))return "不能跨世界选区";
        var points=new ArrayList<>(d.points);boolean closed=false;
        switch(action){
            case "add" -> {if(points.size()>=128)return "顶点已达上限";Point v=new Point(x,z);if(points.contains(v))return "顶点已存在";points.add(v);}
            case "undo" -> {if(!points.isEmpty())points.removeLast();}
            case "clear" -> points.clear();
            case "close" -> {String error=DistrictPolygon.validate(points);if(error!=null)return error;closed=true;}
            default -> {return "操作无效";}
        }
        drafts.put(p.getUniqueId(),new Draft(d.world,d.target,points,closed,d.y));updateDraft(p);return null;
    }
    public String moveVertex(Player p,int index,int x,int z){
        Draft d=draft(p);if(d==null||!d.world.equals(p.getWorld().getName())||index<0||index>=d.points.size())return "选区无效";
        if(Math.abs((long)x)>30000000||Math.abs((long)z)>30000000)return "坐标超出世界范围";
        var points=new ArrayList<>(d.points);points.set(index,new Point(x,z));
        String error=DistrictPolygon.validate(points);if(error!=null)return error;
        drafts.put(p.getUniqueId(),new Draft(d.world,d.target,points,true,d.y));updateDraft(p);return null;
    }
    public void cancel(Player p){drafts.remove(p.getUniqueId());editBase.remove(p.getUniqueId());updateDraft(p);}
    private void updateDraft(Player p){if(plugin.getClientUiBridge()!=null)plugin.getClientUiBridge().sendDistrictDraft(p);}
    public String saveDraft(Player p,String name){
        Draft d=draft(p);if(d==null||!d.closed)return "请先闭合选区";
        if(!p.getWorld().getName().equals(d.world))return "世界不匹配";
        String err=DistrictPolygon.validate(d.points);if(err!=null)return err;
        Region old=d.target.isBlank()?null:district(d.target);
        if(!d.target.isBlank()&&old==null)return "地区不存在";
        if(old!=null&&!old.equals(editBase.get(p.getUniqueId())))return "地区已被修改，请重新加载选区";
        String title=old==null?name.trim():old.name;
        if(title.isBlank()||title.length()>64||title.chars().anyMatch(Character::isISOControl))return "地区名称无效";
        if(old==null&&district(title)!=null)return "地区名称已存在";
        int minX=d.points.stream().mapToInt(Point::x).min().orElseThrow(),maxX=d.points.stream().mapToInt(Point::x).max().orElseThrow();
        int minZ=d.points.stream().mapToInt(Point::z).min().orElseThrow(),maxZ=d.points.stream().mapToInt(Point::z).max().orElseThrow();
        if(old!=null&&old.hasSpawn()&&!DistrictPolygon.contains(d.points,old.spawnX,old.spawnZ))return "传送点不在新边界内，请先调整传送点";
        Region r=new Region(old==null?UUID.randomUUID().toString():old.id,title,d.world,RegionType.DISTRICT,null,minX,minZ,maxX,maxZ,
                old==null?Region.UNSET:old.spawnX,old==null?64:old.spawnY,old==null?Region.UNSET:old.spawnZ,old!=null&&old.visible,d.points,old==null?0:old.yaw,old==null?0:old.pitch);
        int index=old==null?regions.size():regions.indexOf(old);
        if(old==null)regions.add(r);else regions.set(index,r);
        if(!save()){if(old==null)regions.remove(r);else regions.set(index,old);return "保存失败";}
        audit(p,old==null?"DISTRICT_CREATE":"DISTRICT_BOUNDARY",r);
        cancel(p);return null;
    }
    private void audit(Player p,String action,Region r){if(plugin.getAuditLogManager()!=null)plugin.getAuditLogManager().logRequired(p,action,r.name+" / "+r.id+" / "+r.world+" / "+r.vertices+" / spawn="+r.spawnX+","+r.spawnY+","+r.spawnZ);}
    public String districtAction(Player p,String id,String action){
        if(!p.hasPermission("es2uni.admin"))return "权限不足";
        Region r=district(id);if(r==null)return "地区不存在";
        int index=regions.indexOf(r);Region next=r;
        if("spawn".equals(action)){
            Location l=p.getLocation();
            if(!r.contains(l.getWorld().getName(),l.getBlockX(),l.getBlockZ()))return "传送点必须位于地区内";
            next=new Region(r.id,r.name,r.world,r.type,r.owner,r.x1,r.z1,r.x2,r.z2,l.getBlockX(),l.getBlockY(),l.getBlockZ(),r.visible,r.vertices,l.getYaw(),l.getPitch());
        }else if("visible".equals(action)){
            if(!r.visible&&!r.hasSpawn())return "请先设置传送点";
            next=r.withVisible(!r.visible);
        }else if("delete".equals(action)){
            regions.remove(index);if(!save()){regions.add(index,r);return "保存失败";}
            audit(p,"DISTRICT_DELETE",r);return null;
        }else return "操作无效";
        regions.set(index,next);if(!save()){regions.set(index,r);return "保存失败";}
        audit(p,"DISTRICT_"+action.toUpperCase(Locale.ROOT),next);return null;
    }
    public boolean deleteTerritoryAdmin(Player p,String name){
        if(!p.hasPermission("es2uni.admin"))return false;
        Region r=getAllTerritories().stream().filter(v->v.name.equalsIgnoreCase(name)).findFirst().orElse(null);
        if(r==null)return false;
        int index=regions.indexOf(r);regions.remove(index);
        if(!save()){regions.add(index,r);return false;}
        return true;
    }
    public String teleportDistrict(Player p,String id){
        Region r=district(id);
        if(r==null||(!r.visible&&!p.hasPermission("es2uni.admin"))||!r.hasSpawn())return "传送点不可用";
        World w=Bukkit.getWorld(r.world);if(w==null)return "世界未加载";
        Location l=r.teleportLoc(w);
        if(!r.contains(r.world,l.getBlockX(),l.getBlockZ())||l.getBlockY()<=w.getMinHeight()||l.getBlockY()>=w.getMaxHeight()-1)return "传送点无效";
        if(!l.getBlock().isPassable()||!l.clone().add(0,1,0).getBlock().isPassable()||!l.clone().subtract(0,1,0).getBlock().getType().isSolid())return "传送点不安全";
        return p.teleport(l) ? null : "传送失败";
    }
    public RegionManager(ES2UniPlugin plugin) {
        this.plugin   = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "regions.yml");
        load();
    }

    // ── Selection ─────────────────────────────────────────────────────────────

    public void setPos1(UUID player, String world, int x, int z) {
        pos1.put(player, new int[]{x, z});
        posWorld.put(player, world);
    }

    public void setPos2(UUID player, String world, int x, int z) {
        pos2.put(player, new int[]{x, z});
    }

    public boolean hasSelection(UUID player) {
        return pos1.containsKey(player) && pos2.containsKey(player);
    }

    public String getSelectionInfo(UUID player) {
        if (!hasSelection(player)) return null;
        int[] p1 = pos1.get(player);
        int[] p2 = pos2.get(player);
        return String.format("(%d,%d) → (%d,%d) | 世界: %s | 面积: %d",
                p1[0], p1[1], p2[0], p2[1], posWorld.get(player),
                (long) Math.abs(p2[0]-p1[0]+1) * Math.abs(p2[1]-p1[1]+1));
    }

    public long getSelectionArea(UUID player) {
        if (!hasSelection(player)) return 0;
        int[] p1 = pos1.get(player);
        int[] p2 = pos2.get(player);
        return (long) Math.abs(p2[0]-p1[0]+1) * Math.abs(p2[1]-p1[1]+1);
    }

    // ── Create / Delete ───────────────────────────────────────────────────────

    public boolean createDistrict(UUID creator, String name) {
        Player p=Bukkit.getPlayer(creator);
        if(p!=null&&draft(p)!=null)return saveDraft(p,name)==null;
        if (!hasSelection(creator)) return false;
        int[] p1    = pos1.remove(creator);
        int[] p2    = pos2.remove(creator);
        String world = posWorld.remove(creator);
        if(p==null||!p.hasPermission("es2uni.admin")||!p.getWorld().getName().equals(world))return false;
        int x=Math.min(p1[0],p2[0]),z=Math.min(p1[1],p2[1]),xx=Math.max(p1[0],p2[0]),zz=Math.max(p1[1],p2[1]);
        drafts.put(creator,new Draft(world,"",List.of(new Point(x,z),new Point(xx,z),new Point(xx,zz),new Point(x,zz)),true,p.getLocation().getBlockY()));
        return saveDraft(p,name)==null;
    }

    /** 检查选区是否与已有领地重叠（区域不限制）。返回冲突的领地，无冲突返回 null。 */
    public Region checkTerritoryOverlap(UUID player) {
        if (!hasSelection(player)) return null;
        int[] p1 = pos1.get(player);
        int[] p2 = pos2.get(player);
        String w = posWorld.get(player);
        int ax1 = Math.min(p1[0], p2[0]), ax2 = Math.max(p1[0], p2[0]);
        int az1 = Math.min(p1[1], p2[1]), az2 = Math.max(p1[1], p2[1]);
        for (Region r : regions) {
            if (r.type() != RegionType.TERRITORY) continue;
            if (!r.world().equals(w)) continue;
            int bx1 = Math.min(r.x1(), r.x2()), bx2 = Math.max(r.x1(), r.x2());
            int bz1 = Math.min(r.z1(), r.z2()), bz2 = Math.max(r.z1(), r.z2());
            if (ax1 <= bx2 && ax2 >= bx1 && az1 <= bz2 && az2 >= bz1) return r;
        }
        return null;
    }

    public boolean claimTerritory(UUID owner, String name, int spawnX, int spawnY, int spawnZ) {
        if (!hasSelection(owner)) return false;
        int[] p1    = pos1.remove(owner);
        int[] p2    = pos2.remove(owner);
        String world = posWorld.remove(owner);
        regions.add(new Region(UUID.randomUUID().toString(), name, world,
                RegionType.TERRITORY, owner, p1[0], p1[1], p2[0], p2[1],
                spawnX, spawnY, spawnZ, false));
        save(); return true;
    }

    public Optional<Region> setSpawn(String name, UUID requester, boolean isAdmin, int x, int y, int z) {
        for (int i = 0; i < regions.size(); i++) {
            Region r = regions.get(i);
            if (r.type() != RegionType.TERRITORY) continue;
            if (!r.name().equalsIgnoreCase(name)) continue;
            if (!isAdmin && !requester.equals(r.owner())) continue;
            Region next = r.withSpawn(x, y, z);
            regions.set(i, next);
            save();
            return Optional.of(next);
        }
        return Optional.empty();
    }

    public boolean deleteByName(String name, UUID requester, boolean isAdmin) {
        return regions.removeIf(r -> r.name().equalsIgnoreCase(name)
                && (isAdmin || (r.owner() != null && r.owner().equals(requester))))
                && (save() || true);
    }

    /**
     * 删除领地并返回被删除的 Region（用于计算退款）。
     * 找不到 / 无权限返回 null。
     */
    public Region deleteByNameWithInfo(String name, UUID requester, boolean isAdmin) {
        for (int i = 0; i < regions.size(); i++) {
            Region r = regions.get(i);
            if (!r.name().equalsIgnoreCase(name)) continue;
            if (!isAdmin && (r.owner() == null || !r.owner().equals(requester))) continue;
            regions.remove(i);
            save();
            return r;
        }
        return null;
    }

    /**
     * Toggle territory visibility.
     * @return new state (true=public), or empty if not found / no permission.
     */
    public Optional<Boolean> toggleVisible(String name, UUID requester, boolean isAdmin) {
        for (int i = 0; i < regions.size(); i++) {
            Region r = regions.get(i);
            if (r.type() != RegionType.TERRITORY) continue;
            if (!r.name().equalsIgnoreCase(name)) continue;
            if (!isAdmin && !requester.equals(r.owner())) continue;
            boolean next = !r.visible();
            regions.set(i, r.withVisible(next));
            save();
            return Optional.of(next);
        }
        return Optional.empty();
    }

    // ── Query ─────────────────────────────────────────────────────────────────

    public RegionResult getLocation(String world, int x, int z) {
        Region bestDistrict  = null;
        Region bestTerritory = null;
        for (Region r : regions) {
            if (!r.contains(world, x, z)) continue;
            if (r.type() == RegionType.DISTRICT) {
                if (bestDistrict == null || r.area() < bestDistrict.area())
                    bestDistrict = r;
            } else {
                if (bestTerritory == null || r.area() < bestTerritory.area())
                    bestTerritory = r;
            }
        }
        return new RegionResult(bestDistrict, bestTerritory);
    }

    public List<Region> getAll()              { return Collections.unmodifiableList(regions); }
    public List<Region> getByOwner(UUID uuid) { return regions.stream().filter(r -> uuid.equals(r.owner())).toList(); }
    public List<Region> getDistricts()        { return regions.stream().filter(r -> r.type() == RegionType.DISTRICT).toList(); }
    public List<Region> getAllTerritories()   { return regions.stream().filter(r -> r.type() == RegionType.TERRITORY).toList(); }
    public List<Region> getPublicTerritories(){ return regions.stream().filter(r -> r.type() == RegionType.TERRITORY && r.visible()).toList(); }

    // ── Persistence ───────────────────────────────────────────────────────────

    private void load() {
        if (!dataFile.exists()) return;
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(dataFile);
        List<?> list = cfg.getList("regions", Collections.emptyList());
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> raw)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) raw;
            try {
                int spawnY  = m.containsKey("spawnY")  ? ((Number) m.get("spawnY")).intValue() : 64;
                int spawnX  = m.containsKey("spawnX")  ? ((Number) m.get("spawnX")).intValue() : Region.UNSET;
                int spawnZ  = m.containsKey("spawnZ")  ? ((Number) m.get("spawnZ")).intValue() : Region.UNSET;
                boolean vis = m.containsKey("visible") && (Boolean) m.get("visible");
                List<Point> vertices=new ArrayList<>();
                if(m.containsKey("vertices")){
                    if(!(m.get("vertices") instanceof List<?> points))throw new IllegalArgumentException("vertices");
                    for(Object point:points){
                        if(!(point instanceof List<?> pair)||pair.size()!=2)throw new IllegalArgumentException("vertex");
                        vertices.add(new Point(((Number)pair.get(0)).intValue(),((Number)pair.get(1)).intValue()));
                    }
                    if(DistrictPolygon.validate(vertices)!=null)throw new IllegalArgumentException("polygon");
                }
                regions.add(new Region(
                        (String) m.get("id"),
                        (String) m.get("name"),
                        (String) m.get("world"),
                        RegionType.valueOf((String) m.get("type")),
                        m.get("owner") != null ? UUID.fromString((String) m.get("owner")) : null,
                        vertices.isEmpty()?((Number)m.get("x1")).intValue():vertices.stream().mapToInt(Point::x).min().orElseThrow(),
                        vertices.isEmpty()?((Number)m.get("z1")).intValue():vertices.stream().mapToInt(Point::z).min().orElseThrow(),
                        vertices.isEmpty()?((Number)m.get("x2")).intValue():vertices.stream().mapToInt(Point::x).max().orElseThrow(),
                        vertices.isEmpty()?((Number)m.get("z2")).intValue():vertices.stream().mapToInt(Point::z).max().orElseThrow(),
                        spawnX, spawnY, spawnZ, vis,vertices,((Number)m.getOrDefault("yaw",0)).floatValue(),((Number)m.getOrDefault("pitch",0)).floatValue()));
            } catch (Exception ex) {loadFailed=true;plugin.getLogger().warning("地区记录读取失败: "+m.get("id")+" / "+ex.getMessage());}
        }
    }

    private boolean save() {
        if(loadFailed){plugin.getLogger().warning("地区文件含有无效记录，禁止覆盖");return false;}
        FileConfiguration cfg = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Region r : regions) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id",      r.id());
            m.put("name",    r.name());
            m.put("world",   r.world());
            m.put("type",    r.type().name());
            m.put("owner",   r.owner() != null ? r.owner().toString() : null);
            m.put("x1", r.x1()); m.put("z1", r.z1());
            m.put("x2", r.x2()); m.put("z2", r.z2());
            if (r.hasSpawn()) {
                m.put("spawnX", r.spawnX());
                m.put("spawnZ", r.spawnZ());
            }
            m.put("spawnY",  r.spawnY());
            m.put("visible", r.visible());
            if(!r.vertices.isEmpty())m.put("vertices",r.vertices.stream().map(v->List.of(v.x(),v.z())).toList());
            m.put("yaw",r.yaw);m.put("pitch",r.pitch);
            list.add(m);
        }
        cfg.set("regions", list);
        try {
            File temp=new File(dataFile.getParentFile(),"regions.yml.tmp");cfg.save(temp);
            try{java.nio.file.Files.move(temp.toPath(),dataFile.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}
            catch(java.nio.file.AtomicMoveNotSupportedException ex){java.nio.file.Files.move(temp.toPath(),dataFile.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("regions.yml 保存失败: " + e.getMessage());
            return false;
        }
    }
}
