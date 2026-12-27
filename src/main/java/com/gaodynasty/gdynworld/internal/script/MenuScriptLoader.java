package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.MenuScript;
import java.lang.reflect.Modifier;
import java.nio.file.*;
import java.util.*;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/** Separate local source set. Never consumes a world pack, a remote snapshot or a previous server loader. */
public final class MenuScriptLoader {
    private MenuScriptLoader() {}
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();

    private static void scan(Path root,String id,Map<String,ScriptLibrary.Found> files) throws java.io.IOException {
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)) return;
        try(var paths=Files.walk(root)) {
            for(Path path:paths.filter(f->f.toString().endsWith(".java")).sorted().toList()) {
                if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) continue;
                String relative=root.relativize(path).toString().replace('\\','/');
                var src=ScriptLibrary.packFile(id+"/"+relative,Files.readString(path));
                if(files.putIfAbsent(src.id(),src)!=null) throw new IllegalArgumentException("Duplicate menu script "+src.id());
            }
        }
    }

    public static List<MenuScript> load() throws Exception {
        var sources=new LinkedHashMap<String,ScriptLibrary.Found>();
        for(var file:ModList.get().getModFiles()) {
            if(!file.getMods().isEmpty()) scan(file.getFile().findResource("lordera_menu_scripts"),file.getMods().get(0).getModId(),sources);
        }
        scan(FMLPaths.GAMEDIR.get().resolve("gdynworld/menu_scripts"),"local",sources);
        if(sources.isEmpty()) return List.of();
        var lib=new ScriptLibrary(false);
        var parent=MenuScriptLoader.class.getClassLoader();
        lib.compileSources(sources,parent);
        var loader=lib.newGeneration(parent);
        List<MenuScript> out=new ArrayList<>();
        for(var entry:lib.entries().values()) {
            if(!entry.errors.isEmpty()) { LOG.error("Menu script {}: {}",entry.id,entry.errors); continue; }
            for(String name:new TreeSet<>(entry.classes.keySet())) {
                try {
                    var type=Class.forName(name,false,loader);
                    if(!MenuScript.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())) continue;
                    out.add(type.asSubclass(MenuScript.class).getDeclaredConstructor().newInstance());
                } catch(ReflectiveOperationException | LinkageError ex) { LOG.error("Loading menu script {}",name,ex); }
            }
        }
        return out;
    }
}
