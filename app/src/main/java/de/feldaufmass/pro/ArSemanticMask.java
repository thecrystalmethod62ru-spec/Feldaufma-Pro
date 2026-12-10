package de.feldaufmass.pro;

/** Pascal VOC categories from the pinned DeepLab model only.
 * Unknown/background is neutral; never evidence of a fixed structure.
 * Mask coordinates use the unrotated camera image, with exact frame identity.
 * No mask can confirm or alter a metric pose. */
final class ArSemanticMask {
    static final int SIZE=257, CLASSES=21;
    static final float MIN_CONFIDENCE=.85f;
    private final byte[] movable;
    final long timestamp;
    ArSemanticMask(long timestamp,byte[] movable){
        if(timestamp<=0||movable.length!=SIZE*SIZE)throw new IllegalArgumentException("Invalid semantic mask");
        this.timestamp=timestamp;this.movable=movable.clone();
    }
    static boolean potentiallyMovable(int category){
        switch(category){
            case 1:case 2:case 3:case 4:case 6:case 7:case 8:
            case 10:case 12:case 13:case 14:case 15:case 17:case 19:return true;
            default:return false;
        }
    }
    // Accept probability output only; uncalibrated logits are neutral.
    static ArSemanticMask fromProbabilities(long timestamp,float[] values){
        if(values==null||values.length!=SIZE*SIZE*CLASSES)
            throw new IllegalArgumentException("Unexpected tensor");
        byte[] mask=new byte[SIZE*SIZE];
        for(int p=0;p<mask.length;p++){
            int best=-1;float max=-1,sum=0;
            for(int c=0;c<CLASSES;c++){
                float value=values[p*CLASSES+c];
                if(!Float.isFinite(value)||value<0||value>1){best=-1;break;}
                sum+=value;if(value>max){best=c;max=value;}
            }
            if(best>=0&&Math.abs(sum-1)<.02&&max>=MIN_CONFIDENCE&&potentiallyMovable(best))mask[p]=1;
        }
        return new ArSemanticMask(timestamp,mask);
    }
    boolean movableAt(long frame,int width,int height,double x,double y){
        if(frame!=timestamp||width<=0||height<=0||!Double.isFinite(x)||!Double.isFinite(y)
                ||x<0||y<0||x>=width||y>=height)return false;
        int mx=(int)(x*SIZE/width),my=(int)(y*SIZE/height);
        // Reject uncertain boundaries: require the immediate neighborhood.
        if(mx<1||my<1||mx>=SIZE-1||my>=SIZE-1)return false;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)
            if(movable[(my+dy)*SIZE+mx+dx]!=1)return false;
        return true;
    }
}
