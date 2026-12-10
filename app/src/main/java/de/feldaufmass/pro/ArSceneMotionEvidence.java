package de.feldaufmass.pro;

/** Advisory evidence of spatially concentrated reprojection disagreements.
 * A mismatched region may be moving, occluded or simply repetitive texture.
 * No object label, metric vote or permanent landmark removal is inferred. */
final class ArSceneMotionEvidence {
    private static final int GRID=4, MIN_INLIERS=20;
    static final class Result {
        final int suspectRegions, suspectMatches;
        Result(int regions,int matches){suspectRegions=regions;suspectMatches=matches;}
        boolean concentrated(){return suspectRegions>0;}
    }
    static Result assess(double[] predictedX,double[] predictedY,double[] actualX,double[] actualY,
                         boolean[] inlier,double cx,double cy,double fx,double fy,double scale){
        int n=inlier.length;
        if(predictedX.length!=n||predictedY.length!=n||actualX.length!=n||actualY.length!=n
                ||!Double.isFinite(cx)||!Double.isFinite(cy)||!Double.isFinite(fx)||!Double.isFinite(fy)
                ||fx<=0||fy<=0||!Double.isFinite(scale)||scale<=0)return new Result(0,0);
        int[] good=new int[GRID*GRID],bad=new int[GRID*GRID];
        int totalGood=0;
        for(int i=0;i<n;i++){
            double x=predictedX[i],y=predictedY[i],u=actualX[i],v=actualY[i];
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(u)||!Double.isFinite(v))continue;
            double nx=(x-cx)/fx,ny=(y-cy)/fy;
            if(Math.abs(nx)>=.8||Math.abs(ny)>=.8)continue;
            int cell=(int)((ny+.8)*GRID/1.6)*GRID+(int)((nx+.8)*GRID/1.6);
            if(cell<0||cell>=good.length)continue;
            double dx=u-x,dy=v-y,error=dx*dx+dy*dy;
            if(inlier[i]&&error<=9*scale*scale){good[cell]++;totalGood++;}
            else if(!inlier[i]&&error>=64*scale*scale)bad[cell]++;
        }
        if(totalGood<MIN_INLIERS)return new Result(0,0);
        int regions=0,matches=0;
        for(int i=0;i<bad.length;i++){
            int elsewhere=0;
            for(int j=0;j<good.length;j++)if(i!=j&&good[j]>=3)elsewhere++;
            if(bad[i]>=6&&bad[i]>=2*good[i]&&elsewhere>=3){regions++;matches+=bad[i];}
        }
        return new Result(regions,matches);
    }
}
