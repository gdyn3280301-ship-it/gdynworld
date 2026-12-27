package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.Carving;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlock;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Arrays;
import java.util.function.Consumer;

/** Local world-axis coordinates 0..15. First edit starts empty. Writes on the server game thread only. */
public final class Chisel {
    private Chisel() {}
    private static final BlockState AIR=Blocks.AIR.defaultBlockState();

    private static SlotBlockEntity find(Level level,BlockPos pos) {
        if(!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof SlotBlockEntity be)) return null;
        return be.getBlockState().getBlock() instanceof SlotBlock b && b.spec!=null && b.spec.carved() ? be : null;
    }

    public static boolean editable(Level level, BlockPos pos) { return find(level,pos)!=null; }

    public static BlockState bit(Level level,BlockPos pos,int x,int y,int z) {
        var be=find(level,pos);
        int i=index(x,y,z);
        return be==null || be.grid()==null ? AIR : be.grid().get(i);
    }

    /** Null and air erase. Materials contribute visual block states, never ticking block entities. */
    public static boolean setBit(Level level, BlockPos pos, int x,int y,int z, BlockState material) {
        return edit(level,pos,e->e.set(x,y,z,material));
    }

    public static boolean edit(Level level, BlockPos pos, Consumer<Editor> operation) {
        if(!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return false;
        var be=find(level,pos);
        if(be==null) return false;
        var before=be.grid();
        var editor=new Editor(before);
        operation.accept(editor);
        if(!editor.dirty || be.isRemoved() || be.grid()!=before || find(level,pos)!=be) return false;
        be.setGrid(new Carving(editor.cells));
        return true;
    }

    /** Restore the unedited model and collision. */
    public static boolean reset(Level level,BlockPos pos) {
        if(!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return false;
        var be=find(level,pos);
        if(be==null || be.grid()==null) return false;
        be.setGrid(null);
        return true;
    }

    private static int index(int x,int y,int z) {
        if((x|y|z)<0 || (x|y|z)>15) throw new IndexOutOfBoundsException("Expected cell 0..15");
        return x|(z<<4)|(y<<8);
    }

    public static final class Editor {
        private final BlockState[] cells;
        private boolean dirty;
        private Editor(Carving grid) {
            cells=grid==null ? new BlockState[Carving.SIZE] : grid.copy();
            if(grid==null) Arrays.fill(cells,AIR);
        }
        public BlockState get(int x,int y,int z) { return cells[index(x,y,z)]; }
        public Editor set(int x,int y,int z,BlockState material) {
            if(material!=null && material.getBlock() instanceof SlotBlock)
                throw new IllegalArgumentException("Recursive slot material");
            int i=index(x,y,z);
            var next=material==null || material.isAir() ? AIR : material;
            if(cells[i]!=next) { cells[i]=next; dirty=true; }
            return this;
        }
        /** Lower bounds inclusive, upper bounds exclusive. */
        public Editor fill(int x,int y,int z,int endX,int endY,int endZ,BlockState material) {
            index(x,y,z);
            if(endX<x || endY<y || endZ<z || endX>16 || endY>16 || endZ>16)
                throw new IllegalArgumentException("Invalid fill bounds");
            for(int j=y;j<endY;j++) for(int k=z;k<endZ;k++) for(int i=x;i<endX;i++) set(i,j,k,material);
            return this;
        }
    }
}
