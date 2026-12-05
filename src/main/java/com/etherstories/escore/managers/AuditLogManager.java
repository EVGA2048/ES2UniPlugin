package com.etherstories.escore.managers;

import com.etherstories.escore.ES2UniPlugin;
import org.bukkit.entity.Player;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 操作审计日志。资产恢复记录始终保留。
 */
public class AuditLogManager {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MEMORY_CAP = 200;

    private final ES2UniPlugin plugin;
    private final File dir;
    private final List<String> recent = Collections.synchronizedList(new ArrayList<>());

    public AuditLogManager(ES2UniPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "audit");
        prune();
        org.bukkit.Bukkit.getScheduler().runTaskTimerAsynchronously(plugin,this::prune,20L*3600,20L*3600);
    }

    private synchronized void prune(){
        LocalDate cutoff=LocalDate.now().minusDays(6);
        File[] files=dir.listFiles((d,n)->n.matches("audit-[0-9]{4}-[0-9]{2}-[0-9]{2}[.]log"));
        if(files!=null)for(File f:files)try{
            LocalDate date=LocalDate.parse(f.getName().substring(6,16));
            if(date.isBefore(cutoff))Files.deleteIfExists(f.toPath());
        }catch(IOException|java.time.DateTimeException ex){plugin.getLogger().warning("清理审计日志失败: "+f.getName());}
        synchronized(recent){recent.removeIf(line->line.length()>=10&&line.substring(0,10).compareTo(cutoff.toString())<0);}
    }
    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("audit.enabled", true);
    }

    public void log(Player actor, String action, String detail) {
        if (!isEnabled()) return;
        String name = actor != null ? actor.getName() : "CONSOLE";
        String uuid = actor != null ? actor.getUniqueId().toString() : "-";
        logRaw(name, uuid, action, detail == null ? "" : detail);
    }

    public void logRaw(String actorName, String actorUuid, String action, String detail) {
        if (!isEnabled()) return;
        append(actorName,actorUuid,action,detail);
    }

    public void logRequired(Player actor,String action,String detail) {
        append(actor==null?"CONSOLE":actor.getName(),actor==null?"-":actor.getUniqueId().toString(),action,detail);
    }

    private static String safe(String text,int max){
        if(text==null)return "";
        String clean=text.replaceAll("[\\p{Cntrl}]"," ").replace('|','/');
        return clean.length()>max?clean.substring(0,max):clean;
    }

    private synchronized void append(String actorName,String actorUuid,String action,String detail) {
        actorName=safe(actorName,64);actorUuid=safe(actorUuid,64);action=safe(action,64);detail=safe(detail,2048);
        String line = TS.format(LocalDateTime.now()) + " | " + actorName + " (" + actorUuid + ") | "
                + action + (detail == null || detail.isBlank() ? "" : " | " + detail);
        synchronized(recent){recent.add(line);while(recent.size()>MEMORY_CAP)recent.remove(0);}

        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("无法创建审计目录: " + dir.getAbsolutePath());
            return;
        }
        File file = new File(dir, "audit-" + LocalDate.now() + ".log");
        try (BufferedWriter w = new BufferedWriter(new FileWriter(file, StandardCharsets.UTF_8, true))) {
            w.write(line);
            w.newLine();
        } catch (IOException e) {
            plugin.getLogger().warning("写入审计日志失败: " + e.getMessage());
        }
    }

    /** 最近内存日志，新在后。 */
    public List<String> getRecent(int limit) {
        synchronized (recent) {
            int from = Math.max(0, recent.size() - Math.max(1, limit));
            return new ArrayList<>(recent.subList(from, recent.size()));
        }
    }

    public List<String> readToday(int limit) {
        List<String> lines=new ArrayList<>(readPage(LocalDate.now(),0,Math.max(1,Math.min(200,limit))).lines());
        Collections.reverse(lines);
        return lines;
    }

    public record Page(List<String> lines,boolean older) {}
    public synchronized Page readPage(LocalDate day,int page,int size){
        if(day.isBefore(LocalDate.now().minusDays(6))||day.isAfter(LocalDate.now()))return new Page(List.of(),false);
        int n=Math.max(1,Math.min(200,size));
        int skip=Math.max(0,Math.min(99,page))*n;
        File file=new File(dir,"audit-"+day+".log");
        if(!file.isFile())return new Page(List.of(),false);
        java.util.ArrayDeque<String> tail=new java.util.ArrayDeque<>();
        int cap=skip+n+1;
        try(var reader=Files.newBufferedReader(file.toPath(),StandardCharsets.UTF_8)){
            String line;
            while((line=reader.readLine())!=null){
                if(tail.size()>=cap)tail.removeFirst();
                tail.addLast(line.length()>600?line.substring(0,600):line);
            }
        }catch(IOException ex){plugin.getLogger().warning("读取审计日志失败: "+ex.getMessage());return new Page(List.of(),false);}
        var it=tail.descendingIterator();
        for(int i=0;i<skip&&it.hasNext();i++)it.next();
        List<String> result=new ArrayList<>();
        while(it.hasNext()&&result.size()<n)result.add(it.next());
        return new Page(List.copyOf(result),it.hasNext());
    }
}
