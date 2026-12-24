#include <cstdio>
#include <cstdlib>
#include <vector>
#include <algorithm>
#include <chrono>
#include <cstring>
#include <cmath>
static inline float fmx(float a,float b){return a>b?a:b;} static inline float fmn(float a,float b){return a<b?a:b;}
const int G=16,N=G*G*G,LB=256;const float I=6; int M,nc;int cs[70];
#define MX 13000
alignas(64) float vel[N*8],nx[MX],ny[MX],nz[MX],sx[MX],sy[MX],sz[MX],tx[MX],ty[MX],tz[MX],ma[MX],mb[MX],mu[MX],ms[MX],mt[MX],js[MX],jt[MX];
alignas(64) float ax[4][MX],ay[4][MX],az[4][MX],bx[4][MX],by[4][MX],bz[4][MX],bias[4][MX],em[4][MX],jnn[4][MX];int a[MX],b[MX];
void build(){static int A[MX],B[MX],D[MX],c[MX],d[MX];static unsigned long long used[N];int m=0;for(int x=0;x<G;x++)for(int y=0;y<G;y++)for(int z=0;z<G;z++){int i=(x*G+y)*G+z;if(x+1<G){A[m]=i;B[m]=i+G*G;D[m++]=0;}if(y+1<G){A[m]=i;B[m]=i+G;D[m++]=1;}if(z+1<G){A[m]=i;B[m]=i+1;D[m++]=2;}}M=m;std::vector<int> perm(N);for(int i=0;i<N;i++)perm[i]=i;srand(1);for(int i=N-1;i>0;i--)std::swap(perm[i],perm[rand()%(i+1)]);
for(int i=0;i<M;i++){auto u=used[A[i]]|used[B[i]];int k=__builtin_ctzll(~u);c[i]=k;used[A[i]]|=1ull<<k;used[B[i]]|=1ull<<k;nc=std::max(nc,k+1);}for(int i=0;i<M;i++)cs[c[i]+1]++;for(int i=0;i<nc;i++)cs[i+1]+=cs[i];int at[70];memcpy(at,cs,sizeof cs);for(int i=0;i<M;i++){int j=at[c[i]]++;a[j]=perm[A[i]];b[j]=perm[B[i]];d[j]=D[i];}
for(int i=0;i<M;i++){float n[3]={},s[3]={},t[3]={};n[d[i]]=1;s[(d[i]+1)%3]=1;t[(d[i]+2)%3]=1;nx[i]=n[0];ny[i]=n[1];nz[i]=n[2];sx[i]=s[0];sy[i]=s[1];sz[i]=s[2];tx[i]=t[0];ty[i]=t[1];tz[i]=t[2];ma[i]=mb[i]=1;mu[i]=ms[i]=mt[i]=.5f;for(int p=0;p<4;p++){float u=(p&1)?-.5f:.5f,w=(p&2)?-.5f:.5f,ra[3],rb[3];for(int k=0;k<3;k++){ra[k]=n[k]*.5f+s[k]*u+t[k]*w;rb[k]=-n[k]*.5f+s[k]*u+t[k]*w;}
ax[p][i]=ra[1]*n[2]-ra[2]*n[1];ay[p][i]=ra[2]*n[0]-ra[0]*n[2];az[p][i]=ra[0]*n[1]-ra[1]*n[0];bx[p][i]=rb[1]*n[2]-rb[2]*n[1];by[p][i]=rb[2]*n[0]-rb[0]*n[2];bz[p][i]=rb[0]*n[1]-rb[1]*n[0];em[p][i]=1/(2+I*(ax[p][i]*ax[p][i]+ay[p][i]*ay[p][i]+az[p][i]*az[p][i])*2);}}}
void reset(){srand(2);for(int i=0;i<N*8;i++)vel[i]=(i&7)<3?rand()/(float)RAND_MAX-.5f:0;memset(jnn,0,sizeof jnn);memset(js,0,sizeof js);memset(jt,0,sizeof jt);}
struct T{alignas(64) float vax[LB],vay[LB],vaz[LB],wax[LB],way[LB],waz[LB],vbx[LB],vby[LB],vbz[LB],wbx[LB],wby[LB],wbz[LB],l[LB],tot[LB];} tl;
static void scalar(int from,int to){float* v=vel;
    for(int i=from;i<to;i++){int A=a[i]*8,B=b[i]*8;
      float vax=v[A],vay=v[A+1],vaz=v[A+2],wax=v[A+3],way=v[A+4],waz=v[A+5],vbx=v[B],vby=v[B+1],vbz=v[B+2],wbx=v[B+3],wby=v[B+4],wbz=v[B+5];
      float X=nx[i],Y=ny[i],Z=nz[i],mA=ma[i],mB=mb[i],tot=0;
      for(int p=0;p<4;p++){float x1=ax[p][i],y1=ay[p][i],z1=az[p][i],x2=bx[p][i],y2=by[p][i],z2=bz[p][i];
        float dv=(vbx-vax)*X+(vby-vay)*Y+(vbz-vaz)*Z+wbx*x2+wby*y2+wbz*z2-wax*x1-way*y1-waz*z1;
        float o=jnn[p][i],q=fmx(o-em[p][i]*(dv+bias[p][i]),0.f),l=q-o;jnn[p][i]=q;tot+=q;
        float k=l*mA,h=l*mB,g=l*I;vax-=k*X;vay-=k*Y;vaz-=k*Z;vbx+=h*X;vby+=h*Y;vbz+=h*Z;wax-=g*x1;way-=g*y1;waz-=g*z1;wbx+=g*x2;wby+=g*y2;wbz+=g*z2;}
      float lim=mu[i]*tot;
      {float x=sx[i],y=sy[i],z=sz[i];float dv=(vbx-vax)*x+(vby-vay)*y+(vbz-vaz)*z,o=js[i],q=fmx(-lim,fmn(lim,o-ms[i]*dv)),l=q-o;js[i]=q;vax-=l*mA*x;vay-=l*mA*y;vaz-=l*mA*z;vbx+=l*mB*x;vby+=l*mB*y;vbz+=l*mB*z;}
      {float x=tx[i],y=ty[i],z=tz[i];float dv=(vbx-vax)*x+(vby-vay)*y+(vbz-vaz)*z,o=jt[i],q=fmx(-lim,fmn(lim,o-mt[i]*dv)),l=q-o;jt[i]=q;vax-=l*mA*x;vay-=l*mA*y;vaz-=l*mA*z;vbx+=l*mB*x;vby+=l*mB*y;vbz+=l*mB*z;}
      v[A]=vax;v[A+1]=vay;v[A+2]=vaz;v[A+3]=wax;v[A+4]=way;v[A+5]=waz;v[B]=vbx;v[B+1]=vby;v[B+2]=vbz;v[B+3]=wbx;v[B+4]=wby;v[B+5]=wbz;}
  }
static void imp(float* __restrict x1,float* __restrict y1,float* __restrict z1,float* __restrict x2,float* __restrict y2,float* __restrict z2,float* __restrict X,float* __restrict Y,float* __restrict Z,float* __restrict o,int s,int n){for(int k=0;k<n;k++)o[k]=(x2[k]-x1[k])*X[s+k]+(y2[k]-y1[k])*Y[s+k]+(z2[k]-z1[k])*Z[s+k];}
static void ang(float* __restrict x1,float* __restrict y1,float* __restrict z1,float* __restrict x2,float* __restrict y2,float* __restrict z2,float* __restrict a1,float* __restrict a2,float* __restrict a3,float* __restrict b1,float* __restrict b2,float* __restrict b3,float* __restrict o,int s,int n){for(int k=0;k<n;k++)o[k]+=x2[k]*b1[s+k]+y2[k]*b2[s+k]+z2[k]*b3[s+k]-x1[k]*a1[s+k]-y1[k]*a2[s+k]-z1[k]*a3[s+k];}
static void clampN(float* __restrict l,float* __restrict j,float* __restrict e,float* __restrict bi,float* __restrict tot,int s,int n){for(int k=0;k<n;k++){float o=j[s+k],q=fmx(o-e[s+k]*(l[k]+bi[s+k]),0.f);j[s+k]=q;l[k]=q-o;tot[k]+=q;}}
static void lin(float* __restrict x,float* __restrict y,float* __restrict z,float* __restrict X,float* __restrict Y,float* __restrict Z,float* __restrict m,float* __restrict l,int s,int n,float g){for(int k=0;k<n;k++){float h=l[k]*m[s+k]*g;x[k]+=h*X[s+k];y[k]+=h*Y[s+k];z[k]+=h*Z[s+k];}}
static void rot(float* __restrict x,float* __restrict y,float* __restrict z,float* __restrict X,float* __restrict Y,float* __restrict Z,float* __restrict l,int s,int n,float g){for(int k=0;k<n;k++){float h=l[k]*g;x[k]+=h*X[s+k];y[k]+=h*Y[s+k];z[k]+=h*Z[s+k];}}
static void clampF(float* __restrict l,float* __restrict j,float* __restrict e,float* __restrict tot,float* __restrict u,int s,int n){for(int k=0;k<n;k++){float o=j[s+k],w=u[s+k]*tot[k],q=fmx(-w,fmn(w,o-e[s+k]*l[k]));j[s+k]=q;l[k]=q-o;}}
static void fr(T& t,float* __restrict X,float* __restrict Y,float* __restrict Z,float* __restrict e,float* __restrict j,int s,int n){imp(t.vax,t.vay,t.vaz,t.vbx,t.vby,t.vbz,X,Y,Z,t.l,s,n);clampF(t.l,j,e,t.tot,mu,s,n);lin(t.vax,t.vay,t.vaz,X,Y,Z,ma,t.l,s,n,-1);lin(t.vbx,t.vby,t.vbz,X,Y,Z,mb,t.l,s,n,1);}
static void chunk(T& t,int s,int n){float* v=vel;
    for(int k=0;k<n;k++){int A=a[s+k]*8,B=b[s+k]*8;t.vax[k]=v[A];t.vay[k]=v[A+1];t.vaz[k]=v[A+2];t.wax[k]=v[A+3];t.way[k]=v[A+4];t.waz[k]=v[A+5];t.vbx[k]=v[B];t.vby[k]=v[B+1];t.vbz[k]=v[B+2];t.wbx[k]=v[B+3];t.wby[k]=v[B+4];t.wbz[k]=v[B+5];t.tot[k]=0;}
    for(int p=0;p<4;p++){
      imp(t.vax,t.vay,t.vaz,t.vbx,t.vby,t.vbz,nx,ny,nz,t.l,s,n);
      ang(t.wax,t.way,t.waz,t.wbx,t.wby,t.wbz,ax[p],ay[p],az[p],bx[p],by[p],bz[p],t.l,s,n);
      clampN(t.l,jnn[p],em[p],bias[p],t.tot,s,n);
      lin(t.vax,t.vay,t.vaz,nx,ny,nz,ma,t.l,s,n,-1);lin(t.vbx,t.vby,t.vbz,nx,ny,nz,mb,t.l,s,n,1);
      rot(t.wax,t.way,t.waz,ax[p],ay[p],az[p],t.l,s,n,-I);rot(t.wbx,t.wby,t.wbz,bx[p],by[p],bz[p],t.l,s,n,I);}
    fr(t,sx,sy,sz,ms,js,s,n);fr(t,tx,ty,tz,mt,jt,s,n);
    for(int k=0;k<n;k++){int A=a[s+k]*8,B=b[s+k]*8;v[A]=t.vax[k];v[A+1]=t.vay[k];v[A+2]=t.vaz[k];v[A+3]=t.wax[k];v[A+4]=t.way[k];v[A+5]=t.waz[k];v[B]=t.vbx[k];v[B+1]=t.vby[k];v[B+2]=t.vbz[k];v[B+3]=t.wbx[k];v[B+4]=t.wby[k];v[B+5]=t.wbz[k];}}
void batch(int f,int t){for(int s=f;s<t;s+=LB)chunk(tl,s,std::min(LB,t-s));}
int main(){build();for(int q=0;q<2;q++){std::vector<double> d;for(int r=0;r<150;r++){reset();auto t=std::chrono::steady_clock::now();for(int p=0;p<24;p++)for(int c=0;c<nc;c++)(q?batch:scalar)(cs[c],cs[c+1]);d.push_back(std::chrono::duration<double,std::nano>(std::chrono::steady_clock::now()-t).count());}std::sort(d.begin(),d.end());printf("c++ %-7s 1T  %6.1f\n",q?"batch":"scalar",d[75]/24/M);}}
