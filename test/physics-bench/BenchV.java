import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*;
import jdk.incubator.vector.*;
public class BenchV {
  static final int G=16,N=G*G*G,LB=256; // 刚体 4096
  static int M; static int[] a,b,color; static int[] cs; // 按颜色排好的流形
  static float[] vel=new float[N*8];
  // 每流形
  static float[] nx,ny,nz,sx,sy,sz,tx,ty,tz,ma,mb,mu,ms,mt,js,jt;
  // 每点 [p*M+i]
  static float[][] ax=new float[4][],ay=new float[4][],az=new float[4][],bx=new float[4][],by=new float[4][],bz=new float[4][],bias=new float[4][],em=new float[4][],jn=new float[4][];
  static float I=6f;
  static void build(){
    int[] A=new int[3*N],B=new int[3*N],D=new int[3*N];int m=0;
    for(int x=0;x<G;x++)for(int y=0;y<G;y++)for(int z=0;z<G;z++){int i=(x*G+y)*G+z;
      if(x+1<G){A[m]=i;B[m]=i+G*G;D[m++]=0;} if(y+1<G){A[m]=i;B[m]=i+G;D[m++]=1;} if(z+1<G){A[m]=i;B[m]=i+1;D[m++]=2;}}
    M=m; Random r=new Random(1);
    // 打乱刚体编号，模拟真实的随机访问
    int[] perm=new int[N];for(int i=0;i<N;i++)perm[i]=i;for(int i=N-1;i>0;i--){int j=r.nextInt(i+1);int t=perm[i];perm[i]=perm[j];perm[j]=t;}
    int[] c=new int[M];long[] used=new long[N];int nc=0;
    for(int i=0;i<M;i++){long u=used[A[i]]|used[B[i]];int k=Long.numberOfTrailingZeros(~u);c[i]=k;used[A[i]]|=1L<<k;used[B[i]]|=1L<<k;nc=Math.max(nc,k+1);}
    cs=new int[nc+1];for(int i=0;i<M;i++)cs[c[i]+1]++;for(int i=0;i<nc;i++)cs[i+1]+=cs[i];
    int[] at=cs.clone();a=new int[M];b=new int[M];int[] d=new int[M];
    for(int i=0;i<M;i++){int j=at[c[i]]++;a[j]=perm[A[i]];b[j]=perm[B[i]];d[j]=D[i];}
    nx=new float[M];ny=new float[M];nz=new float[M];sx=new float[M];sy=new float[M];sz=new float[M];tx=new float[M];ty=new float[M];tz=new float[M];ma=new float[M];mb=new float[M];mu=new float[M];ms=new float[M];mt=new float[M];js=new float[M];jt=new float[M];
    float[][][] all={ax,ay,az,bx,by,bz,bias,em,jn};for(var q:all)for(int p=0;p<4;p++)q[p]=new float[M];
    for(int i=0;i<M;i++){float[] n={0,0,0},s={0,0,0},t={0,0,0};n[d[i]]=1;s[(d[i]+1)%3]=1;t[(d[i]+2)%3]=1;
      nx[i]=n[0];ny[i]=n[1];nz[i]=n[2];sx[i]=s[0];sy[i]=s[1];sz[i]=s[2];tx[i]=t[0];ty[i]=t[1];tz[i]=t[2];ma[i]=mb[i]=1;mu[i]=.5f;ms[i]=mt[i]=.5f;
      for(int p=0;p<4;p++){float u=(p&1)==0?.5f:-.5f,w=(p&2)==0?.5f:-.5f;float[] ra=new float[3],rb=new float[3];for(int k=0;k<3;k++){ra[k]=n[k]*.5f+s[k]*u+t[k]*w;rb[k]=-n[k]*.5f+s[k]*u+t[k]*w;}
        ax[p][i]=ra[1]*n[2]-ra[2]*n[1];ay[p][i]=ra[2]*n[0]-ra[0]*n[2];az[p][i]=ra[0]*n[1]-ra[1]*n[0];
        bx[p][i]=rb[1]*n[2]-rb[2]*n[1];by[p][i]=rb[2]*n[0]-rb[0]*n[2];bz[p][i]=rb[0]*n[1]-rb[1]*n[0];
        em[p][i]=1/(2+I*(ax[p][i]*ax[p][i]+ay[p][i]*ay[p][i]+az[p][i]*az[p][i])*2);}}
  }
  static void reset(){Random r=new Random(2);for(int i=0;i<N*8;i++)vel[i]=(i&7)<3?r.nextFloat()-.5f:0;for(int p=0;p<4;p++)Arrays.fill(jn[p],0);Arrays.fill(js,0);Arrays.fill(jt,0);}
  // 逐个流形
  static void scalar(int from,int to){final float[] v=vel;final float I=BenchV.I;
    for(int i=from;i<to;i++){int A=a[i]*8,B=b[i]*8;
      float vax=v[A],vay=v[A+1],vaz=v[A+2],wax=v[A+3],way=v[A+4],waz=v[A+5],vbx=v[B],vby=v[B+1],vbz=v[B+2],wbx=v[B+3],wby=v[B+4],wbz=v[B+5];
      float X=nx[i],Y=ny[i],Z=nz[i],mA=ma[i],mB=mb[i],tot=0;
      for(int p=0;p<4;p++){float x1=ax[p][i],y1=ay[p][i],z1=az[p][i],x2=bx[p][i],y2=by[p][i],z2=bz[p][i];
        float dv=(vbx-vax)*X+(vby-vay)*Y+(vbz-vaz)*Z+wbx*x2+wby*y2+wbz*z2-wax*x1-way*y1-waz*z1;
        float o=jn[p][i],q=Math.max(o-em[p][i]*(dv+bias[p][i]),0f),l=q-o;jn[p][i]=q;tot+=q;
        float k=l*mA,h=l*mB,g=l*I;vax-=k*X;vay-=k*Y;vaz-=k*Z;vbx+=h*X;vby+=h*Y;vbz+=h*Z;wax-=g*x1;way-=g*y1;waz-=g*z1;wbx+=g*x2;wby+=g*y2;wbz+=g*z2;}
      float lim=mu[i]*tot;
      {float x=sx[i],y=sy[i],z=sz[i];float dv=(vbx-vax)*x+(vby-vay)*y+(vbz-vaz)*z,o=js[i],q=Math.max(-lim,Math.min(lim,o-ms[i]*dv)),l=q-o;js[i]=q;vax-=l*mA*x;vay-=l*mA*y;vaz-=l*mA*z;vbx+=l*mB*x;vby+=l*mB*y;vbz+=l*mB*z;}
      {float x=tx[i],y=ty[i],z=tz[i];float dv=(vbx-vax)*x+(vby-vay)*y+(vbz-vaz)*z,o=jt[i],q=Math.max(-lim,Math.min(lim,o-mt[i]*dv)),l=q-o;jt[i]=q;vax-=l*mA*x;vay-=l*mA*y;vaz-=l*mA*z;vbx+=l*mB*x;vby+=l*mB*y;vbz+=l*mB*z;}
      v[A]=vax;v[A+1]=vay;v[A+2]=vaz;v[A+3]=wax;v[A+4]=way;v[A+5]=waz;v[B]=vbx;v[B+1]=vby;v[B+2]=vbz;v[B+3]=wbx;v[B+4]=wby;v[B+5]=wbz;}
  }
  static final class T{final float[] vax=new float[LB],vay=new float[LB],vaz=new float[LB],wax=new float[LB],way=new float[LB],waz=new float[LB],vbx=new float[LB],vby=new float[LB],vbz=new float[LB],wbx=new float[LB],wby=new float[LB],wbz=new float[LB],l=new float[LB],tot=new float[LB];}
  static final ThreadLocal<T> TL=ThreadLocal.withInitial(T::new);
  // 成批：同一颜色内互不相干，先搬到连续数组，再用普通循环（JIT 自动向量化）
  static void batch(int from,int to){T t=TL.get();for(int s=from;s<to;s+=LB)chunk(t,s,Math.min(LB,to-s));}
  static void chunk(T t,int s,int n){final float[] v=vel;
    for(int k=0;k<n;k++){int A=a[s+k]*8,B=b[s+k]*8;t.vax[k]=v[A];t.vay[k]=v[A+1];t.vaz[k]=v[A+2];t.wax[k]=v[A+3];t.way[k]=v[A+4];t.waz[k]=v[A+5];t.vbx[k]=v[B];t.vby[k]=v[B+1];t.vbz[k]=v[B+2];t.wbx[k]=v[B+3];t.wby[k]=v[B+4];t.wbz[k]=v[B+5];t.tot[k]=0;}
    for(int p=0;p<4;p++){
      imp(t.vax,t.vay,t.vaz,t.vbx,t.vby,t.vbz,nx,ny,nz,t.l,s,n);
      ang(t.wax,t.way,t.waz,t.wbx,t.wby,t.wbz,ax[p],ay[p],az[p],bx[p],by[p],bz[p],t.l,s,n);
      clampN(t.l,jn[p],em[p],bias[p],t.tot,s,n);
      lin(t.vax,t.vay,t.vaz,nx,ny,nz,ma,t.l,s,n,-1);lin(t.vbx,t.vby,t.vbz,nx,ny,nz,mb,t.l,s,n,1);
      rot(t.wax,t.way,t.waz,ax[p],ay[p],az[p],t.l,s,n,-I);rot(t.wbx,t.wby,t.wbz,bx[p],by[p],bz[p],t.l,s,n,I);}
    fr(t,sx,sy,sz,ms,js,s,n);fr(t,tx,ty,tz,mt,jt,s,n);
    for(int k=0;k<n;k++){int A=a[s+k]*8,B=b[s+k]*8;v[A]=t.vax[k];v[A+1]=t.vay[k];v[A+2]=t.vaz[k];v[A+3]=t.wax[k];v[A+4]=t.way[k];v[A+5]=t.waz[k];v[B]=t.vbx[k];v[B+1]=t.vby[k];v[B+2]=t.vbz[k];v[B+3]=t.wbx[k];v[B+4]=t.wby[k];v[B+5]=t.wbz[k];}}
  static void imp(float[] x1,float[] y1,float[] z1,float[] x2,float[] y2,float[] z2,float[] X,float[] Y,float[] Z,float[] o,int s,int n){for(int k=0;k<n;k++)o[k]=(x2[k]-x1[k])*X[s+k]+(y2[k]-y1[k])*Y[s+k]+(z2[k]-z1[k])*Z[s+k];}
  static void ang(float[] x1,float[] y1,float[] z1,float[] x2,float[] y2,float[] z2,float[] a1,float[] a2,float[] a3,float[] b1,float[] b2,float[] b3,float[] o,int s,int n){for(int k=0;k<n;k++)o[k]+=x2[k]*b1[s+k]+y2[k]*b2[s+k]+z2[k]*b3[s+k]-x1[k]*a1[s+k]-y1[k]*a2[s+k]-z1[k]*a3[s+k];}
  static void clampN(float[] l,float[] j,float[] e,float[] bi,float[] tot,int s,int n){for(int k=0;k<n;k++){float o=j[s+k],q=Math.max(o-e[s+k]*(l[k]+bi[s+k]),0f);j[s+k]=q;l[k]=q-o;tot[k]+=q;}}
  static void lin(float[] x,float[] y,float[] z,float[] X,float[] Y,float[] Z,float[] m,float[] l,int s,int n,float g){for(int k=0;k<n;k++){float h=l[k]*m[s+k]*g;x[k]+=h*X[s+k];y[k]+=h*Y[s+k];z[k]+=h*Z[s+k];}}
  static void rot(float[] x,float[] y,float[] z,float[] X,float[] Y,float[] Z,float[] l,int s,int n,float g){for(int k=0;k<n;k++){float h=l[k]*g;x[k]+=h*X[s+k];y[k]+=h*Y[s+k];z[k]+=h*Z[s+k];}}
  static void clampF(float[] l,float[] j,float[] e,float[] tot,float[] u,int s,int n){for(int k=0;k<n;k++){float o=j[s+k],w=u[s+k]*tot[k],q=Math.max(-w,Math.min(w,o-e[s+k]*l[k]));j[s+k]=q;l[k]=q-o;}}
  static void fr(T t,float[] X,float[] Y,float[] Z,float[] e,float[] j,int s,int n){imp(t.vax,t.vay,t.vaz,t.vbx,t.vby,t.vbz,X,Y,Z,t.l,s,n);clampF(t.l,j,e,t.tot,mu,s,n);lin(t.vax,t.vay,t.vaz,X,Y,Z,ma,t.l,s,n,-1);lin(t.vbx,t.vby,t.vbz,X,Y,Z,mb,t.l,s,n,1);}

  static final VectorSpecies<Float> S=FloatVector.SPECIES_256;static final int W=8;
  static void vec(int from,int to){T t=TL.get();int i=from;for(;i+W<=to;i+=W)w8(t,i);if(i<to)scalar(i,to);}
  static void w8(T t,int i){final float[] v=vel;
    for(int k=0;k<W;k++){int A=a[i+k]*8,B=b[i+k]*8;t.vax[k]=v[A+0];t.vay[k]=v[A+1];t.vaz[k]=v[A+2];t.wax[k]=v[A+3];t.way[k]=v[A+4];t.waz[k]=v[A+5];t.vbx[k]=v[B+0];t.vby[k]=v[B+1];t.vbz[k]=v[B+2];t.wbx[k]=v[B+3];t.wby[k]=v[B+4];t.wbz[k]=v[B+5];}
FloatVector vax=FloatVector.fromArray(S,t.vax,0);FloatVector vay=FloatVector.fromArray(S,t.vay,0);FloatVector vaz=FloatVector.fromArray(S,t.vaz,0);FloatVector wax=FloatVector.fromArray(S,t.wax,0);FloatVector way=FloatVector.fromArray(S,t.way,0);FloatVector waz=FloatVector.fromArray(S,t.waz,0);FloatVector vbx=FloatVector.fromArray(S,t.vbx,0);FloatVector vby=FloatVector.fromArray(S,t.vby,0);FloatVector vbz=FloatVector.fromArray(S,t.vbz,0);FloatVector wbx=FloatVector.fromArray(S,t.wbx,0);FloatVector wby=FloatVector.fromArray(S,t.wby,0);FloatVector wbz=FloatVector.fromArray(S,t.wbz,0);
FloatVector X=FloatVector.fromArray(S,nx,i);FloatVector Y=FloatVector.fromArray(S,ny,i);FloatVector Z=FloatVector.fromArray(S,nz,i);FloatVector mA=FloatVector.fromArray(S,ma,i);FloatVector mB=FloatVector.fromArray(S,mb,i);FloatVector tot=FloatVector.zero(S);
for(int p=0;p<4;p++){FloatVector x1=FloatVector.fromArray(S,ax[p],i);FloatVector y1=FloatVector.fromArray(S,ay[p],i);FloatVector z1=FloatVector.fromArray(S,az[p],i);FloatVector x2=FloatVector.fromArray(S,bx[p],i);FloatVector y2=FloatVector.fromArray(S,by[p],i);FloatVector z2=FloatVector.fromArray(S,bz[p],i);FloatVector o=FloatVector.fromArray(S,jn[p],i);FloatVector dv=vbx.sub(vax).mul(X).add(vby.sub(vay).mul(Y)).add(vbz.sub(vaz).mul(Z)).add(wbx.mul(x2)).add(wby.mul(y2)).add(wbz.mul(z2)).sub(wax.mul(x1)).sub(way.mul(y1)).sub(waz.mul(z1));FloatVector q=o.sub(FloatVector.fromArray(S,em[p],i).mul(dv.add(FloatVector.fromArray(S,bias[p],i)))).max(0f),l=q.sub(o);q.intoArray(jn[p],i);tot=tot.add(q);FloatVector k=l.mul(mA),h=l.mul(mB),g=l.mul(I);vax=vax.sub(k.mul(X));vbx=vbx.add(h.mul(X));wax=wax.sub(g.mul(x1));wbx=wbx.add(g.mul(x2));vay=vay.sub(k.mul(Y));vby=vby.add(h.mul(Y));way=way.sub(g.mul(y1));wby=wby.add(g.mul(y2));vaz=vaz.sub(k.mul(Z));vbz=vbz.add(h.mul(Z));waz=waz.sub(g.mul(z1));wbz=wbz.add(g.mul(z2));}
FloatVector lim=FloatVector.fromArray(S,mu,i).mul(tot),neg=lim.neg();
{FloatVector x=FloatVector.fromArray(S,sx,i);FloatVector y=FloatVector.fromArray(S,sy,i);FloatVector z=FloatVector.fromArray(S,sz,i);FloatVector o=FloatVector.fromArray(S,js,i),dv=vbx.sub(vax).mul(x).add(vby.sub(vay).mul(y)).add(vbz.sub(vaz).mul(z)),q=o.sub(FloatVector.fromArray(S,ms,i).mul(dv)).min(lim).max(neg),l=q.sub(o),k=l.mul(mA),h=l.mul(mB);q.intoArray(js,i);vax=vax.sub(k.mul(x));vbx=vbx.add(h.mul(x));vay=vay.sub(k.mul(y));vby=vby.add(h.mul(y));vaz=vaz.sub(k.mul(z));vbz=vbz.add(h.mul(z));}
{FloatVector x=FloatVector.fromArray(S,tx,i);FloatVector y=FloatVector.fromArray(S,ty,i);FloatVector z=FloatVector.fromArray(S,tz,i);FloatVector o=FloatVector.fromArray(S,jt,i),dv=vbx.sub(vax).mul(x).add(vby.sub(vay).mul(y)).add(vbz.sub(vaz).mul(z)),q=o.sub(FloatVector.fromArray(S,mt,i).mul(dv)).min(lim).max(neg),l=q.sub(o),k=l.mul(mA),h=l.mul(mB);q.intoArray(jt,i);vax=vax.sub(k.mul(x));vbx=vbx.add(h.mul(x));vay=vay.sub(k.mul(y));vby=vby.add(h.mul(y));vaz=vaz.sub(k.mul(z));vbz=vbz.add(h.mul(z));}
vax.intoArray(t.vax,0);vay.intoArray(t.vay,0);vaz.intoArray(t.vaz,0);wax.intoArray(t.wax,0);way.intoArray(t.way,0);waz.intoArray(t.waz,0);vbx.intoArray(t.vbx,0);vby.intoArray(t.vby,0);vbz.intoArray(t.vbz,0);wbx.intoArray(t.wbx,0);wby.intoArray(t.wby,0);wbz.intoArray(t.wbz,0);
for(int k=0;k<W;k++){int A=a[i+k]*8,B=b[i+k]*8;v[A+0]=t.vax[k];v[A+1]=t.vay[k];v[A+2]=t.vaz[k];v[A+3]=t.wax[k];v[A+4]=t.way[k];v[A+5]=t.waz[k];v[B+0]=t.vbx[k];v[B+1]=t.vby[k];v[B+2]=t.vbz[k];v[B+3]=t.wbx[k];v[B+4]=t.wby[k];v[B+5]=t.wbz[k];}}
  interface K{void run(int f,int t);}
  static void pass(K k){for(int c=0;c+1<cs.length;c++)k.run(cs[c],cs[c+1]);}
  // 多线程：一次提交，各颜色之间用原子计数过栅栏，不反复提交任务
  static void par(K k,int passes,int th,ForkJoinPool pool)throws Exception{int nc=cs.length-1,st=passes*nc;AtomicIntegerArray next=new AtomicIntegerArray(st*16),done=new AtomicIntegerArray(st*16);
    Runnable w=()->{for(int s=0;s<st;s++){int c=s%nc,f=cs[c],e=cs[c+1],nb=(e-f+LB-1)/LB,i;while((i=next.getAndIncrement(s*16))<nb){k.run(f+i*LB,Math.min(e,f+(i+1)*LB));done.incrementAndGet(s*16);}
      while(done.get(s*16)<nb)Thread.onSpinWait();}};
    List<ForkJoinTask<?>> l=new ArrayList<>();for(int i=1;i<th;i++)l.add(pool.submit(w));w.run();for(var f:l)f.get();}
  static double med(Callable<Void> c,int reps)throws Exception{double[] d=new double[reps];for(int i=0;i<reps;i++){reset();long t=System.nanoTime();c.call();d[i]=System.nanoTime()-t;}Arrays.sort(d);return d[reps/2];}
  public static void main(String[] x)throws Exception{build();int P=24; // 3 子步×(约束+松弛)×4
    ForkJoinPool pool=new ForkJoinPool(6);
    reset();for(int i=0;i<P;i++)pass(BenchV::scalar);double h1=0;for(float f:vel)h1+=Math.abs(f);reset();for(int i=0;i<P;i++)pass(BenchV::vec);double h2=0;for(float f:vel)h2+=Math.abs(f);
    System.out.printf("manifolds=%d colors=%d checksum scalar=%.4f batch=%.4f%n",M,cs.length-1,h1,h2);
    K[] ks={BenchV::scalar,BenchV::vec};String[] nm={"scalar","vector"};
    for(int round=0;round<2;round++)for(int q=0;q<2;q++){K k=ks[q];med(()->{for(int i=0;i<P;i++)pass(k);return null;},120);double t=med(()->{for(int i=0;i<P;i++)pass(k);return null;},80);
      if(round==1)System.out.printf("java %-7s 1T  %6.1f ns/manifold/pass%n",nm[q],t/P/M);
      if(round==1)for(int th:new int[]{2,3,4}){final int T_=th;double u=med(()->{par(k,P,T_,pool);return null;},120);System.out.printf("java %-7s %dT  %6.1f%n",nm[q],th,u/P/M);}}
  }
}
