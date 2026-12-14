package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import com.sun.jna.*;
import com.sun.jna.win32.StdCallLibrary;
import java.io.*;
import java.nio.*;
import java.nio.file.Path;
import java.util.*;

/** Minecraft may disable AWT clipboard access. Copy native data while locked, decode after closing. */
final class WindowsClipboard {
    interface User extends StdCallLibrary {
        boolean OpenClipboard(Pointer owner);
        boolean CloseClipboard();
        Pointer GetClipboardData(int format);
    }
    interface Shell extends StdCallLibrary {
        int DragQueryFileW(Pointer drop,int index,char[] path,int length);
    }
    interface Kernel extends StdCallLibrary {
        Pointer GlobalLock(Pointer handle);
        boolean GlobalUnlock(Pointer handle);
        com.sun.jna.platform.win32.BaseTSD.SIZE_T GlobalSize(Pointer handle);
    }
    static List<AgentAttachment> read() throws IOException {
        var user=Native.load("user32",User.class);
        var paths=new ArrayList<Path>();
        byte[] dib=null;
        if (!user.OpenClipboard(null)) throw new IOException();
        try {
            Pointer drop=user.GetClipboardData(15); // CF_HDROP
            if (drop!=null) {
                var shell=Native.load("shell32",Shell.class);
                int count=shell.DragQueryFileW(drop,-1,null,0);
                if (count<1 || count>AgentAttachment.MAX_COUNT) throw new IOException();
                for (int i=0;i<count;i++) {
                    char[] path=new char[32768];
                    int n=shell.DragQueryFileW(drop,i,path,path.length);
                    if (n<=0 || n>=path.length-1) throw new IOException();
                    paths.add(Path.of(new String(path,0,n)));
                }
            } else {
                Pointer handle=user.GetClipboardData(8); // CF_DIB
                if (handle==null) throw new IOException();
                var kernel=Native.load("kernel32",Kernel.class);
                long size=kernel.GlobalSize(handle).longValue();
                if (size<40 || size>80_001_024) throw new IOException();
                Pointer pixels=kernel.GlobalLock(handle);
                if (pixels==null) throw new IOException();
                try { dib=pixels.getByteArray(0,(int)size); }
                finally { kernel.GlobalUnlock(handle); }
            }
        } finally { user.CloseClipboard(); }
        if (dib==null) return AgentImages.load(paths);
        var data=ByteBuffer.wrap(dib).order(ByteOrder.LITTLE_ENDIAN);
        int header=data.getInt(0),width=data.getInt(4),height=data.getInt(8);
        int bits=data.getShort(14), compression=data.getInt(16);
        if (header<40 || width<=0 || height==0 || Math.abs((long)height)*width>20_000_000
                || bits!=24 && bits!=32 || compression!=0 && compression!=3) throw new IOException();
        int rows=Math.abs(height),stride=((width*bits+31)/32)*4;
        long start=(long)header+(compression==3 && header==40?12:0);
        if (start+(long)stride*rows>dib.length) throw new IOException();
        var image=new java.awt.image.BufferedImage(width,rows,java.awt.image.BufferedImage.TYPE_INT_RGB);
        int[] line=new int[width];
        for(int y=0;y<rows;y++) {
            int p=(int)start+y*stride;
            for(int x=0;x<width;x++,p+=bits/8)
                line[x]=(dib[p]&255)|((dib[p+1]&255)<<8)|((dib[p+2]&255)<<16);
            image.setRGB(0,height>0?rows-y-1:y,width,1,line,0,width);
        }
        return List.of(AgentImages.resize("Clipboard.png",image));
    }
}
