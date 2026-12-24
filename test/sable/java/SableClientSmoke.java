package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import static org.lwjgl.opengl.GL30C.*;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="gdynworld_crystal_test",value=Dist.CLIENT)
public final class SableClientSmoke {
    private static boolean started;
    private static int ticks;
    private static final net.minecraft.core.BlockPos SHAFT_POS = new net.minecraft.core.BlockPos(0, 176, 3);
    private static int visibleTicks, responseWait;
    private static final net.minecraft.resources.ResourceLocation SHAFT =
            net.minecraft.resources.ResourceLocation.parse("create:shaft");
    private static final boolean MIXED = Boolean.getBoolean("gdynworld.mixedRender");

    private static final boolean PLATFORM = Boolean.getBoolean("gdynworld.platformSmoke");
    private static final Vec3 CENTRE = new Vec3(-.5,174.875,.5);
    private static final ScriptBase OWNER = new ScriptBase() {};
    private static Collider deck, remote;
    private static volatile long remoteId;
    private static volatile int destination=256;
    private static volatile double remoteX;

    @SubscribeEvent
    static void driveRemote(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
        if(!PLATFORM || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
                || level!=level.getServer().overworld() || remote==null || !remote.active()) return;
        remoteX=remote.pose().position().x-CENTRE.x;
        if(remoteX!=destination) {
            double step=Math.clamp(destination-remoteX,-32.0,32.0);
            remote.moveTo(new Pose(CENTRE.add(remoteX+step,12,0)));
        }
    }
    private static volatile long deckId;
    private static float initialWalk;
    private static int liftSamples;
    private static volatile Vec3 serverFeet;
    private static final Vec3 RAMP_ORIGIN = new Vec3(0,181,0);
    private static volatile long rampId;
    private static volatile Vec3 serverLocal;
    private static double previousX;

    private static void descend(Minecraft mc, int frame) {
        var server=mc.getSingleplayerServer();
        var player=mc.player;
        var uuid=player.getUUID();
        if(frame==80) server.execute(()->{
            try {
                var shape=Colliders.fromGlb(Files.readAllBytes(Path.of("scene-test/deck.glb")));
                deck=Colliders.create(OWNER,server.overworld(),shape,new Pose(RAMP_ORIGIN),Motion.KINEMATIC);
                rampId=deck.id();
                server.getPlayerList().getPlayer(uuid).connection.teleport(4,182.5,0,90,0);
            } catch(java.io.IOException ex) { throw new AssertionError(ex); }
        });
        if(frame<94) return;
        var pose=Colliders.sample(mc.level,rampId,1);
        if(pose==null) throw new AssertionError("Missing moving GLB");
        var local=pose.local(player.position());
        var axis=pose.rotate(new Vec3(1,0,0));
        double edge=local.x+player.getBbWidth()*.5*(Math.abs(axis.x)+Math.abs(axis.z));
        double top=Math.min(1.5,.5+edge/3);
        if(frame<=140) {
            if(!player.onGround() || Math.abs(local.y-top)>.0005)
                throw new AssertionError("Ramp contact lost "+frame+" local="+local+" top="+top);
            if(frame>94 && Math.abs(previousX-local.x-.12)>.009)
                throw new AssertionError("Ramp hitch "+frame+" previous="+previousX+" local="+local);
            previousX=local.x;
        }
        if(frame==110) mc.options.keyShift.setDown(true);
        if(frame==120 && !player.isShiftKeyDown()) throw new AssertionError("Missing sneak input");
        if(frame==135) mc.options.keyShift.setDown(false);
        if(frame<140) {
            player.setDeltaMovement(-.12*axis.x,player.getDeltaMovement().y,-.12*axis.z);
            double t=(frame-93)*.025;
            server.execute(()->deck.moveTo(new Pose(RAMP_ORIGIN.add(0,1-Math.cos(t),0),
                    new Quaterniond().rotationY(t))));
        } else {
            player.setDeltaMovement(0,player.getDeltaMovement().y,0);
            if(frame==150) server.execute(()->serverLocal=deck.pose().local(server.getPlayerList().getPlayer(uuid).position()));
            if(frame==156) {
                if(serverLocal==null || serverLocal.distanceTo(local)>.005 || Math.abs(local.x+1.52)>.04)
                    throw new AssertionError("Descent mismatch server="+serverLocal+" client="+local);
                System.out.println("PLATFORM_DESCENT 46 moving GLB steps, server="+serverLocal+" client="+local);
                server.execute(()->deck.close());
            }
        }
    }

    private static void sprintDown(Minecraft mc,int tick) {
        var server=mc.getSingleplayerServer();
        var player=mc.player;
        var uuid=player.getUUID();
        if(tick==1) server.execute(()->{
            try {
                var shape=Colliders.fromGlb(Files.readAllBytes(Path.of("scene-test/deck.glb")));
                var level=server.overworld();
                level.setBlockAndUpdate(new net.minecraft.core.BlockPos(3,190,0),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                deck=Colliders.create(OWNER,level,shape,new Pose(new Vec3(0,189.5,.5)),Motion.STATIC);
                server.getPlayerList().getPlayer(uuid).connection.teleport(4,191,.5,90,0);
            } catch(java.io.IOException ex) { throw new AssertionError(ex); }
        });
        if(tick==15) {
            mc.options.keyUp.setDown(true);
            mc.options.keySprint.setDown(true);
        }
        if(tick>=19 && tick<=32) {
            double x=player.getX();
            double top=190+Math.min(1,(x+player.getBbWidth()*.5)/3);
            if(!player.isSprinting() || !player.onGround() || player.xo-x<.19 || Math.abs(player.getY()-top)>.0005)
                throw new AssertionError("Sprint crest "+tick+" "+player.position()+" dx="+(player.xo-x)+" expected Y="+top);
        }
        if(tick==32) {
            mc.options.keyUp.setDown(false);
            mc.options.keySprint.setDown(false);
            if(player.getX()>1) throw new AssertionError("Did not pass crest");
            System.out.println("PLATFORM_SPRINT crossed stone-backed GLB lip "+player.position());
            server.execute(()->deck.close());
        }
    }

    private static final Vec3 TILT=new Vec3(.5,206,.5);
    private static double lastPanelX;
    private static Vec3 headStart;
    private static void tiltedPanel(Minecraft mc,int frame) {
        var server=mc.getSingleplayerServer();
        var player=mc.player;
        var uuid=player.getUUID();
        if(frame==1) server.execute(()->{
            deck=Colliders.create(OWNER,server.overworld(),Colliders.box(3,.16,2),
                    new Pose(TILT,new Quaterniond().rotationZ(.22)),Motion.KINEMATIC);
            rampId=deck.id();
            server.getPlayerList().getPlayer(uuid).connection.teleport(-.3,206.6,.5,-90,0);
        });
        if(frame<14) return;
        var pose=Colliders.sample(mc.level,rampId,1);
        if(pose==null) throw new AssertionError("Missing tilted panel");
        if(frame<=54) {
            var local=pose.local(player.position());
            if(!player.onGround() || !com.gaodynasty.gdynworld.internal.physics.movement.Movement.standing(player))
                throw new AssertionError("Lost panel "+frame+" "+local);
            if(frame>14) {
                double dx=local.x-lastPanelX;
                if(Math.abs(dx-(frame<=34?.08:-.08)/Math.cos(.22))>.006)
                    throw new AssertionError("Tilt hitch "+frame+" dx="+dx+" local="+local);
            }
            lastPanelX=local.x;
            double t=(frame-13)*.008;
            var axis=pose.rotate(new Vec3(1,0,0)).multiply(1,0,1).normalize().scale(frame<34?.08:-.08);
            player.setDeltaMovement(axis.x,player.getDeltaMovement().y,axis.z);
            if(frame<54) server.execute(()->deck.moveTo(new Pose(TILT.add(0,.14*Math.sin(5*t),0),
                    new Quaterniond().rotationY(t).rotateZ(.22))));
            else {
                player.setDeltaMovement(Vec3.ZERO);
                server.execute(()->server.getPlayerList().getPlayer(uuid).connection.teleport(.5,203.7,.5,0,0));
            }
        } else if(frame>=59) {
            // Start measuring after the teleport and prior platform inertia, before the first upward input.
            if(frame==59) {
                headStart=player.position();
                if(headStart.distanceToSqr(new Vec3(.5,203.7,.5))>4) throw new AssertionError("Underside teleport missed "+headStart);
            }
            var n=pose.rotate(new Vec3(0,1,0));
            double half=player.getBbWidth()*.5;
            double top=pose.local(player.position().add(0,player.getBbHeight(),0)).y+half*(Math.abs(n.x)+Math.abs(n.z));
            if(player.position().subtract(headStart).horizontalDistance()>.002 ||
                    (frame>=70 && (Math.abs(player.getY()-player.yo)>.002 || Math.abs(top+.08)>.0002)))
                throw new AssertionError("Ceiling drift "+frame+" "+player.position()+" start="+headStart+" dy="+(player.getY()-player.yo)+" top="+top);
            player.setDeltaMovement(0,.35,0);
            if(frame==85) {
                System.out.println("PLATFORM_TILT moving incline, reversal and sustained head contact passed");
                server.execute(()->deck.close());
            }
        }
    }

    private static boolean batched;
    private static final com.gaodynasty.gdynworld.api.script.ScriptModel ORB=
            com.gaodynasty.gdynworld.api.script.ScriptModel.define("demo:orb").glb("local:models/survey_orb");
    @SubscribeEvent
    static void instanceProbe(RenderLevelStageEvent e) {
        if(!PLATFORM || batched || visibleTicks<90 || visibleTicks>365 ||
                e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var draw=new WorldDraw(e.getPoseStack(),mc.renderBuffers().bufferSource(),e.getCamera().getPosition(),
                e.getPartialTick().getGameTimeDeltaPartialTick(false),WorldDraw.Stage.ENTITIES);
        var copies=java.util.List.of(new WorldDraw.GlbInstance(new Vec3(-6,224,9),new Quaterniond()),
                new WorldDraw.GlbInstance(new Vec3(6,224,9),new Quaterniond().rotationY(.5)));
        int n=draw.glbInstances(ORB,copies);
        boolean custom=com.gaodynasty.gdynworld.internal.client.RenderMode.custom();
        if(custom && n==0) return; // async asset
        if(n!=(custom?2:0)) throw new AssertionError("Unexpected batch "+n);
        if(!custom && !draw.drawCopy(ORB,copies.getFirst())) return;
        batched=true;
        System.out.println("PASS GLB hardware instances="+n+" custom="+custom);
    }
    private static volatile Vec3 seamFeet;
    private static double lastZ;
    private static void seam(Minecraft mc,int tick) {
        var server=mc.getSingleplayerServer();
        var player=mc.player;
        var id=player.getUUID();
        if(tick==1) server.execute(()->{
            var p=server.getPlayerList().getPlayer(id);
            p.getAbilities().flying=false;
            p.onUpdateAbilities();
            var shape=Colliders.compound(
                new Box(new Pose(new Vec3(0,-.5,0)),new Vec3(3,1,4)),
                new Box(new Pose(new Vec3(0,-.45,3)),new Vec3(3,1,2)),
                new Box(new Pose(new Vec3(0,-.35,5)),new Vec3(3,1,2)),
                new Box(new Pose(new Vec3(0,-.5,8)),new Vec3(3,1,4)));
            deck=Colliders.create(OWNER,server.overworld(),shape,new Pose(new Vec3(.5,214,0)),Motion.KINEMATIC);
            p.connection.teleport(.5,214,.5,0,0);
        });
        if(tick==14) mc.options.keyUp.setDown(true);
        if(tick>=19 && tick<=45) {
            if(tick>19 && player.getZ()-lastZ<.08)
                throw new AssertionError("Step rollback tick="+tick+" from="+lastZ+" client="+player.position()+" server="+seamFeet);
            lastZ=player.getZ();
            server.execute(()->seamFeet=server.getPlayerList().getPlayer(id).position());
        }
        if(tick==45) mc.options.keyUp.setDown(false);
        if(tick==54) server.execute(()->seamFeet=server.getPlayerList().getPlayer(id).position());
        if(tick==58) {
            if(seamFeet.z<6.5 || seamFeet.distanceTo(player.position())>.1)
                throw new AssertionError("Step mismatch "+player.position()+" "+seamFeet);
            System.out.println("PASS small step walk server="+seamFeet+" client="+player.position());
            server.execute(()->{
                deck.close();
                var p=server.getPlayerList().getPlayer(id);
                p.getAbilities().flying=true;
                p.onUpdateAbilities();
            });
        }
    }
    private static void clockAndBrick(Minecraft mc,int frame) {
        var server=mc.getSingleplayerServer();
        var uuid=mc.player.getUUID();
        if(frame==158) server.execute(()->{
            var player=server.getPlayerList().getPlayer(uuid);
            player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            server.overworld().setBlockAndUpdate(new net.minecraft.core.BlockPos(0,183,0),
                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            player.connection.teleport(.5,184,.5,0,0);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CLOCK));
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BRICK));
        });
        if(frame==173) mc.options.keyShift.setDown(true);
        if(frame==180) {
            mc.options.keyShift.setDown(false);
            server.execute(()->server.getPlayerList().getPlayer(uuid).connection.teleport(.5,184.25,3.5,0,0));
        }
        if(frame==193) {
            if(!com.gaodynasty.gdynworld.internal.physics.movement.Movement.standing(mc.player)
                    || Math.abs(mc.player.getY()-184.25)>.001)
                throw new AssertionError("Clock + brick spawn failed "+mc.player.position());
            System.out.println("BLOCK_DRIVE clock + brick player script spawned deck");
        }
    }

    private static void checkDeck(Minecraft mc,int frame) {
        var server=mc.getSingleplayerServer();
        var uuid=mc.player.getUUID();
        if (frame==5) server.execute(()->{
            deck=Colliders.create(OWNER,server.overworld(),
                    Colliders.heightfield(new Vec3(-2.5,.125,-2.5),1,new double[6][6]),
                    new Pose(CENTRE),Motion.KINEMATIC);
            deckId=deck.id();
            remote=Colliders.create(OWNER,server.overworld(),
                    Colliders.convex(java.util.List.of(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1))),
                    new Pose(CENTRE.add(256,12,0)),Motion.KINEMATIC);
            remoteId=remote.id();
        });
        if (frame==20) {
            mc.getEntityRenderDispatcher().setRenderHitBoxes(true);
            if(remoteId==0 || Colliders.sample(mc.level,remoteId,1)!=null) throw new AssertionError("Out of view");
            if(Colliders.sample(mc.level,deckId,1)==null) throw new AssertionError("No tracked deck");
            server.execute(()->server.overworld().removeBlock(new net.minecraft.core.BlockPos(0,174,0),false));
        }
        if (frame==20) destination=0;
        if (frame==41) destination=256;
        if (frame==40 && Colliders.sample(mc.level,remoteId,1)==null)
            throw new AssertionError("Missing full geometry after entering view, server x="+remoteX);
        if (frame==60 && Colliders.sample(mc.level,remoteId,1)!=null)
            throw new AssertionError("Out-of-view collider retained, server x="+remoteX);
        if (frame>=30 && frame<=49) {
            double t=(frame-29)/20.0;
            server.execute(()->deck.moveTo(new Pose(CENTRE.add(0,t,0),new Quaterniond().rotationY(t*Math.PI/2))));
        }
        if(frame==30) initialWalk=mc.player.walkDist;
        if(frame>=30 && frame<=60) {
            if(mc.player.getY()-mc.player.yo>.001) liftSamples++;
            if(Math.abs(mc.player.walkDist-initialWalk)>.001) throw new AssertionError("Passive carry counted as walking");
            for(float partial:new float[]{0,.5f,1}) {
                double feet=net.minecraft.util.Mth.lerp((double)partial,mc.player.yo,mc.player.getY());
                double top=Colliders.sample(mc.level,deckId,partial).position().y+.125;
                if(Math.abs(feet-top)>.0001) throw new AssertionError("Camera/deck drift "+frame+" "+partial+" "+feet+" vs "+top);
            }
        }
        if(frame==65 && liftSamples<2) throw new AssertionError("No interpolated lift samples");
        if(frame==65) server.execute(()->serverFeet=server.getPlayerList().getPlayer(uuid).position());
        if(frame==70) {
            var end=new Vec3(-.5,176,-.5);
            if(serverFeet==null || serverFeet.distanceTo(end)>.04 || mc.player.position().distanceTo(end)>.04)
                throw new AssertionError("Carry mismatch server="+serverFeet+" client="+mc.player.position());
            server.execute(()->com.gaodynasty.gdynworld.internal.physics.PhysicsEngine.purge(
                    type->type==OWNER.getClass()));
        }
        if (frame==78) {
            mc.getEntityRenderDispatcher().setRenderHitBoxes(false);
            if(Colliders.sample(mc.level,deckId,1)!=null || mc.player.getY()>=175.99)
                throw new AssertionError("Ghost platform");
            System.out.println("PLATFORM_SMOKE entered/left tracking, rotated, lifted and purged "+serverFeet);
        }
    }

    @SubscribeEvent
    static void loaded(ClientTickEvent.Post event) {
        if(!Boolean.getBoolean("gdynworld.sableSmoke")) return;
        var client=Minecraft.getInstance();
        if (started && MIXED && client.level != null && client.player != null && client.getOverlay()==null
                && client.screen == null) {
            // Use a fixed, unobstructed sightline above the random spawn, in the fresh test world only.
            if (++ticks == 10) {
                var server = java.util.Objects.requireNonNull(client.getSingleplayerServer());
                var uuid = client.player.getUUID();
                server.execute(() -> {
                    var level = server.overworld();
                    level.setBlockAndUpdate(new net.minecraft.core.BlockPos(0,174,0),
                            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(SHAFT_POS, net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .getOptional(SHAFT).orElseThrow().defaultBlockState());
                    java.util.Objects.requireNonNull(server.getPlayerList().getPlayer(uuid))
                            .connection.teleport(0.5,175,0.5,0,0);
                });
            }
            if (client.level.getBlockEntity(SHAFT_POS) == null ||
                    !SHAFT.equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .getKey(client.level.getBlockState(SHAFT_POS).getBlock()))) {
                if (ticks > 300) throw new AssertionError("Missing Create shaft in smoke world");
                return;
            }
            // A busy integrated server can miss the five-tick observation window.
            if(PLATFORM && ((visibleTicks==69 && serverFeet==null) || (visibleTicks==155 && serverLocal==null))) {
                if(++responseWait>100) throw new AssertionError("Server snapshot timed out");
                return;
            }
            visibleTicks++;
            if(PLATFORM) {
                checkDeck(client,visibleTicks);
                if(visibleTicks>=80 && visibleTicks<=156) descend(client,visibleTicks);
                if(visibleTicks>=157 && visibleTicks<=188) sprintDown(client,visibleTicks-156);
                if(visibleTicks>=189 && visibleTicks<=273) tiltedPanel(client,visibleTicks-188);
                if(visibleTicks>=275 && visibleTicks<=310) clockAndBrick(client,visibleTicks-117);
                if(visibleTicks>=311 && visibleTicks<=370) seam(client,visibleTicks-310);
                if(visibleTicks==371 && !batched) throw new AssertionError("Static GLB batch never available");
            }
            if (visibleTicks != Math.max(PLATFORM?372:2, Integer.getInteger("gdynworld.smokeTicks",80))) return;
            var mode = com.gaodynasty.gdynworld.internal.client.RenderMode.terrainBackend();
            var pipe = com.gaodynasty.gdynworld.internal.client.RenderMode.pipeline();
            if (mode != com.gaodynasty.gdynworld.internal.client.RenderMode.TerrainBackend.SODIUM ||
                    !pipe.name().equals(System.getProperty("gdynworld.expectedPipeline","OFF"))
                    || (com.gaodynasty.gdynworld.internal.client.RenderMode.shaderPack()
                        && com.gaodynasty.gdynworld.internal.client.RenderMode.custom()))
                throw new AssertionError(mode + "/" + pipe);
            try {
                var manager = Class.forName("dev.engine_room.flywheel.api.backend.BackendManager");
                if (!Boolean.TRUE.equals(manager.getMethod("isBackendOn").invoke(null)))
                    throw new AssertionError("Flywheel backend disabled");
                var backend = manager.getMethod("currentBackend").invoke(null);
                var registry = Class.forName("dev.engine_room.flywheel.api.backend.Backend").getField("REGISTRY");
                var id = registry.getType().getMethod("getIdOrThrow", Object.class).invoke(registry.get(null), backend);
                if (pipe.name().equals("ON") && !id.toString().startsWith("irisflw:"))
                    throw new AssertionError("Expected the Iris Flywheel backend, got " + id);
                System.out.println("SABLE_SMOKE Flywheel enabled " + id);
                if (org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
                    var renderer = Class.forName("foundry.veil.api.client.render.VeilRenderSystem")
                            .getMethod("renderer").invoke(null);
                    var shaders = renderer.getClass().getMethod("getShaderManager").invoke(renderer);
                    var sphere = net.minecraft.resources.ResourceLocation.parse("veil:light/indirect_sphere");
                    if (shaders.getClass().getMethod("getShader", sphere.getClass()).invoke(shaders, sphere) == null)
                        throw new AssertionError("Missing " + sphere);
                    System.out.println("SABLE_SMOKE Veil loaded " + sphere);
                }
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            System.out.println("SABLE_SMOKE world rendered " + mode + "/" + pipe);
            ready();
            client.stop();
            return;
        }
        if(!started && client.screen instanceof TitleScreen && client.getOverlay()==null) {
            started=true;
            try {
                var sources=new java.util.LinkedHashMap<String,String>();
                try(var files=Files.list(Path.of("scene-test/demo"))) {
                    for(var file:files.filter(f->f.toString().endsWith(".java")).sorted().toList())
                        sources.put("local/demo/"+file.getFileName(),Files.readString(file));
                }
                var loader=new ClientScriptLoader();
                var batch=loader.load(sources,true,true);
                if(batch.errors()!=0 || batch.scripts()==null) throw new AssertionError("Scene compilation failed");
                for(String name:java.util.List.of("demo.MovingDeckView"))
                    if(batch.scripts().stream().noneMatch(s->s.script().getClass().getName().equals(name)))
                        throw new AssertionError("Missing script "+name);
                for(var loaded:batch.scripts()) if (loaded.script().getClass().getPackageName().equals("demo")) loaded.script().init();
                for(var loaded:batch.scripts()) if (loaded.script().getClass().getPackageName().equals("demo")) loaded.script().close();
                checkTexture();
                System.out.println("SABLE_SMOKE scene client script loaded");
            } catch(java.io.IOException e) { throw new AssertionError(e); }
            System.out.println("SABLE_SMOKE client title ready");
            if (!MIXED) { ready(); client.stop(); return; }
            String name = "RenderSmoke-" + System.currentTimeMillis();
            client.createWorldOpenFlows().createFreshLevel(name,
                    new net.minecraft.world.level.LevelSettings(name,net.minecraft.world.level.GameType.CREATIVE,false,
                            net.minecraft.world.Difficulty.PEACEFUL,true,new net.minecraft.world.level.GameRules(),
                            net.minecraft.world.level.WorldDataConfiguration.DEFAULT),
                    new net.minecraft.world.level.levelgen.WorldOptions(123L,false,false),
                    net.minecraft.world.level.levelgen.presets.WorldPresets::createNormalWorldDimensions,client.screen);
        }
    }

    private static void ready() {
        try { Files.writeString(Path.of("scene-test/ready.txt"),"ready"); }
        catch(java.io.IOException e) { throw new AssertionError(e); }
    }

    private static void checkTexture() {
        try (var png = new com.mojang.blaze3d.platform.NativeImage(96,48,true)) {
            var method = com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.class.getDeclaredMethod("glbTexture",byte[].class);
            method.setAccessible(true);
            var loc = (net.minecraft.resources.ResourceLocation)method.invoke(null, png.asByteArray());
            var tex = Minecraft.getInstance().getTextureManager().getTexture(loc);
            var cfg = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.glbTextureFiltering();
            try {
                for (var mode : com.gaodynasty.gdynworld.internal.config.GdynClientConfig.TextureFiltering.values()) {
                    com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setGlbTextureFiltering(mode);
                    com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.refreshGlbTextureFiltering();
                    tex.bind();
                    int expected = mode.name().equals("OFF") ? 0 : 6;
                    if (glGetTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL)!=expected ||
                            glGetTexParameterf(GL_TEXTURE_2D,GL_TEXTURE_MAX_LOD)!=expected ||
                            glGetTexLevelParameteri(GL_TEXTURE_2D,expected,GL_TEXTURE_WIDTH)!=(expected==0?96:1))
                        throw new AssertionError("Bad sampler " + mode);
                }
            } finally {
                com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setGlbTextureFiltering(cfg);
                com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.refreshGlbTextureFiltering();
            }
            System.out.println("SABLE_SMOKE GLB sampler modes verified");
        } catch(Exception e) { throw new AssertionError(e); }
    }
}
