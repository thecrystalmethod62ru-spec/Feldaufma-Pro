package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArRecoveryPhotoPriorityTest {
    @Test public void priorityIsLocalTemporaryAndBounded(){
        ArRecoveryPhotoPriority p=new ArRecoveryPhotoPriority();
        float[] center={0,0,0};
        p.start(100,7,"map",center);
        center[0]=100;
        assertTrue(p.active(101,7,"map",new float[]{1,0,0}));
        assertFalse(p.active(101,7,"map",new float[]{1.6f,0,0}));
        assertFalse(p.active(101,8,"map",new float[]{0,0,0}));
        assertFalse(p.active(101,7,"other",new float[]{0,0,0}));
        assertFalse(p.active(30101,7,"map",new float[]{0,0,0}));
        for(int i=0;i<4;i++){assertTrue(p.active(101,7,"map",new float[]{0,0,0}));p.requested();}
        assertFalse(p.active(101,7,"map",new float[]{0,0,0}));
        p.start(200,7,"map",new float[]{0,0,0});p.clear();
        assertFalse(p.active(201,7,"map",new float[]{0,0,0}));
    }
    @Test public void invalidCoordinatesCannotCreatePriority(){
        ArRecoveryPhotoPriority p=new ArRecoveryPhotoPriority();
        p.start(0,1,"map",new float[]{Float.NaN,0,0});
        assertFalse(p.active(1,1,"map",new float[]{0,0,0}));
    }
}
