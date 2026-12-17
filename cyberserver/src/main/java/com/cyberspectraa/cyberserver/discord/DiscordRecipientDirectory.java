package com.cyberspectraa.cyberserver.discord;

import com.cyberspectraa.cyberserver.CyberServer;
import com.google.gson.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.*;

/** World-scoped history; immutable snapshot for the Discord thread. */
final class DiscordRecipientDirectory {
    private final Map<UUID,String> names = new HashMap<>();
    private final Path file;
    private volatile List<String> snapshot = List.of();

    DiscordRecipientDirectory(MinecraftServer server) {
        file=server.getWorldPath(LevelResource.ROOT).resolve("cyberserver-mail-recipients.json");
        Path players=server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        Set<UUID> saved=new HashSet<>();
        if(Files.isDirectory(players)) try(var paths=Files.list(players)) {
            paths.filter(p->Files.isRegularFile(p)&&p.getFileName().toString().endsWith(".dat")).forEach(p->{
                try {String n=p.getFileName().toString(); saved.add(UUID.fromString(n.substring(0,n.length()-4)));}catch(IllegalArgumentException ignored){}
            });
        }catch(IOException ex){CyberServer.LOGGER.warn("Could not scan postal player history: {}",ex.getClass().getSimpleName());}
        read(file,saved);
        read(FMLPaths.GAMEDIR.get().resolve("usercache.json"),saved);
        for(UUID id:saved) server.getProfileCache().get(id).ifPresent(profile->put(id,profile.getName()));
        for(ServerPlayer p:server.getPlayerList().getPlayers()) put(p.getUUID(),p.getGameProfile().getName());
        publish();
        if(saved.size()>names.size()) CyberServer.LOGGER.warn("Postal directory: historical UUIDs without recoverable usernames will be indexed on next login.");
    }
    private void read(Path path,Set<UUID> saved) {
        if(!Files.isRegularFile(path))return;
        try(var reader=Files.newBufferedReader(path,StandardCharsets.UTF_8)){
            JsonElement value=JsonParser.parseReader(reader);
            if(!value.isJsonArray())return;
            for(JsonElement element:value.getAsJsonArray())try{
                JsonObject row=element.getAsJsonObject();
                UUID id=UUID.fromString(row.get("uuid").getAsString());
                if(saved.contains(id)) put(id,row.get("name").getAsString());
            }catch(RuntimeException ignored){}
        }catch(IOException|RuntimeException ex){CyberServer.LOGGER.warn("Could not read postal name history: {}",ex.getClass().getSimpleName());}
    }
    private void put(UUID id,String name){if(name!=null&&name.matches("[A-Za-z0-9_]{3,16}"))names.put(id,name);}
    void joined(ServerPlayer p){put(p.getUUID(),p.getGameProfile().getName());publish();}
    List<String> entries(){return snapshot;}
    private void publish(){
        TreeSet<String> sorted=new TreeSet<>(String.CASE_INSENSITIVE_ORDER); sorted.addAll(names.values()); snapshot=List.copyOf(sorted);
        JsonArray data=new JsonArray();
        for(var e:names.entrySet()){JsonObject row=new JsonObject();row.addProperty("uuid",e.getKey().toString());row.addProperty("name",e.getValue());data.add(row);}
        Path temp=null;
        try{temp=Files.createTempFile(file.getParent(),"mail-recipients-",".tmp");Files.writeString(temp,data.toString(),StandardCharsets.UTF_8);
            try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException ex){CyberServer.LOGGER.warn("Could not save postal name history: {}",ex.getClass().getSimpleName());}
        finally{if(temp!=null)try{Files.deleteIfExists(temp);}catch(IOException ignored){}}
    }
}
