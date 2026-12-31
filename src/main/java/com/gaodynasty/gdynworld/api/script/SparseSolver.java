package com.gaodynasty.gdynworld.api.script;

/** Reusable CSR solvers. Use solve for positive definite symmetric systems, solveGeneral
 * for nonsymmetric or indefinite systems. Scripts supply equations and reference nodes.
 * Single caller per workspace. x is the initial guess and result. */
public final class SparseSolver {
    private double[] r={},p={},ap={};
    private double residual;
    public double residual() { return residual; }

    /** Absolute L2 tolerance. Returns iterations, -1 on budget exhaustion, -2 on breakdown. */
    public int solve(int[] row,int[] col,double[] a,double[] rhs,double[] x,double tolerance,int limit) {
        int n=rhs.length;
        validate(row,col,a,rhs,x,tolerance,limit);
        if (r.length<n) { r=new double[n]; p=new double[n]; ap=new double[n]; }
        double rr=0;
        for (int i=0;i<n;i++) {
            double v=rhs[i];
            for(int j=row[i];j<row[i+1];j++) {
                v-=a[j]*x[col[j]];
            }
            r[i]=p[i]=v;
            rr+=v*v;
        }
        for (int step=0;;step++) {
            residual=Math.sqrt(rr);
            if (!Double.isFinite(residual)) return -2;
            if (residual<=tolerance) return step;
            if (step>=limit) return -1;
            double denom=0;
            for (int i=0;i<n;i++) {
                double v=0;
                for(int j=row[i];j<row[i+1];j++) v+=a[j]*p[col[j]];
                ap[i]=v;
                denom+=v*p[i];
            }
            if (!(denom>0) || !Double.isFinite(denom)) return -2;
            double alpha=rr/denom, next=0;
            if (!Double.isFinite(alpha)) return -2;
            for(int i=0;i<n;i++) {
                x[i]+=alpha*p[i];
                r[i]-=alpha*ap[i];
                next+=r[i]*r[i];
            }
            double beta=next/rr;
            for(int i=0;i<n;i++) p[i]=r[i]+beta*p[i];
            rr=next;
        }
    }

    private static void validate(int[] row,int[] col,double[] a,double[] rhs,double[] x,double tolerance,int limit) {
        int n=rhs.length;
        if (x==rhs || a==x || x.length!=n || row.length!=n+1 || row[0]!=0 || row[n]!=a.length
                || col.length!=a.length || !(tolerance>=0) || !Double.isFinite(tolerance) || limit<0)
            throw new IllegalArgumentException("Invalid CSR system");
        for (int i=0;i<n;i++) if (row[i]>row[i+1]) throw new IllegalArgumentException("Invalid CSR offsets");
        for (int j:col) if (j<0 || j>=n) throw new IllegalArgumentException("Invalid CSR column");
    }

    private static final int RESTART=24;
    private static final double RELATIVE_PIVOT=1e-12;

    // Keep low-order terms when a row contains large cancelling contributions.
    // In particular (b - huge) + huge must not erase a nonzero b.
    private static double residualRow(int[] row,int[] col,double[] a,double[] rhs,double[] x,int i) {
        double sum=rhs[i], correction=0;
        for (int j=row[i];j<row[i+1];j++) {
            double term=-a[j]*x[col[j]];
            double next=sum+term;
            correction+=Math.abs(sum)>=Math.abs(term) ? (sum-next)+term : (term-next)+sum;
            sum=next;
        }
        return sum+correction;
    }
    private double[][] basis, h;
    private double[] cos, sin, g;

    /** Restarted GMRES. Same return codes as solve. Checks the true residual at each restart.
     * The caller should scale poorly conditioned systems and handle breakdown or nonconvergence. */
    public int solveGeneral(int[] row,int[] col,double[] a,double[] rhs,double[] x,double tolerance,int limit) {
        validate(row,col,a,rhs,x,tolerance,limit);
        int n=x.length;
        if (basis==null || basis[0].length<n) {
            basis=new double[RESTART+1][n];
            h=new double[RESTART+1][RESTART];
            cos=new double[RESTART];
            sin=new double[RESTART];
            g=new double[RESTART+1];
        }
        int steps=0;
        for (;;) {
            double[] v=basis[0];
            double rr=0;
            for (int i=0;i<n;i++) {
                if (!Double.isFinite(x[i])) {
                    residual=Double.POSITIVE_INFINITY;
                    return -2;
                }
                v[i]=residualRow(row,col,a,rhs,x,i);
                rr=Math.hypot(rr,v[i]);
            }
            residual=rr;
            if (!Double.isFinite(residual)) return -2;
            if (residual<=tolerance) return steps;
            if (steps>=limit) return -1;
            g[0]=residual;
            for (int i=0;i<n;i++) v[i]/=residual;
            int count=0;
            while (count<Math.min(n,RESTART) && steps<limit) {
                int k=count++;
                steps++;
                double[] w=basis[k+1];
                for (int i=0;i<n;i++) {
                    double sum=0;
                    for (int j=row[i];j<row[i+1];j++) sum+=a[j]*basis[k][col[j]];
                    w[i]=sum;
                }
                for (int j=0;j<=k;j++) {
                    double dot=0;
                    for (int i=0;i<n;i++) dot+=w[i]*basis[j][i];
                    h[j][k]=dot;
                    for (int i=0;i<n;i++) w[i]-=dot*basis[j][i];
                }
                double norm=0;
                for (int i=0;i<n;i++) norm+=w[i]*w[i];
                if (!Double.isFinite(norm) || norm<Double.MIN_NORMAL) {
                    norm=0;
                    for (int i=0;i<n;i++) norm=Math.hypot(norm,w[i]);
                } else norm=Math.sqrt(norm);
                for (int j=0;j<k;j++) {
                    double u=h[j][k], b=h[j+1][k];
                    h[j][k]=cos[j]*u+sin[j]*b;
                    h[j+1][k]=cos[j]*b-sin[j]*u;
                }
                double pivot=Math.hypot(h[k][k],norm);
                // Orthogonal rotations preserve column length. Compare the remaining
                // diagonal with the whole column, not an absolute, unit-dependent cutoff.
                double column=pivot;
                for (int j=0;j<k;j++) column=Math.hypot(column,h[j][k]);
                if (!Double.isFinite(column) || !(pivot>RELATIVE_PIVOT*column)) return -2;
                cos[k]=h[k][k]/pivot;
                sin[k]=norm/pivot;
                h[k][k]=pivot;
                g[k+1]=-sin[k]*g[k];
                g[k]*=cos[k];
                // A closed Krylov subspace may already contain the solution. Check
                // the candidate at restart instead of normalizing roundoff as a new vector.
                if (Math.abs(g[k+1])<=tolerance || norm<=Math.ulp(column)*8) break;
                for (int i=0;i<n;i++) w[i]/=norm;
            }
            for (int j=count-1;j>=0;j--) {
                for (int k=j+1;k<count;k++) g[j]-=h[j][k]*g[k];
                g[j]/=h[j][j];
                if (!Double.isFinite(g[j])) return -2;
            }
            // The last Arnoldi vector is no longer needed. Reuse it as scratch
            // so overflow cannot partially overwrite the last finite iterate.
            double[] next=basis[count];
            System.arraycopy(x,0,next,0,n);
            for (int j=0;j<count;j++) for (int i=0;i<n;i++) next[i]+=g[j]*basis[j][i];
            for (int i=0;i<n;i++) if (!Double.isFinite(next[i])) return -2;
            System.arraycopy(next,0,x,0,n);
        }
    }
}
