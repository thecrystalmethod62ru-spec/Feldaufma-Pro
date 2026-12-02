package de.feldaufmass.pro;

import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** A capped unit cylinder oriented between two registered profile axes. */
final class ArProfileTube {
    private static final int SIDES=16;
    private static final int WALL_VERTICES=2*(SIDES+1);
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(
            (WALL_VERTICES+2*(SIDES+2))*3*Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int program, vertex, matrix, start, axis, radius, color;

    private void ringVertex(int i,int end){
        double angle=2*Math.PI*i/SIDES;
        vertices.put((float)Math.cos(angle)).put((float)Math.sin(angle)).put(end);
    }

    void create(){
        vertices.clear();
        for(int i=0;i<=SIDES;i++){ringVertex(i,0);ringVertex(i,1);}
        for(int end=0;end<2;end++){
            vertices.put(0f).put(0f).put(end);
            for(int i=0;i<=SIDES;i++)ringVertex(i,end);
        }
        vertices.flip();
        int vs=ArCameraBackground.shader(GLES20.GL_VERTEX_SHADER,
                "attribute vec3 v; uniform mat4 vp; uniform vec3 a,d; uniform float r; varying float shade;"
                +"void main(){ vec3 t=normalize(d); vec3 ref=abs(t.y)<0.99?vec3(0,1,0):vec3(1,0,0);"
                +"vec3 u=normalize(cross(t,ref)); vec3 n=u*v.x+cross(t,u)*v.y;"
                +"gl_Position=vp*vec4(a+d*v.z+r*n,1); shade=0.68+0.32*dot(n,vec3(0.36,0.8,0.48));}");
        int fs=ArCameraBackground.shader(GLES20.GL_FRAGMENT_SHADER,
                "precision mediump float; uniform vec3 tint; varying float shade;"
                +"void main(){gl_FragColor=vec4(tint*shade,1);}");
        program=GLES20.glCreateProgram();
        GLES20.glAttachShader(program,vs);GLES20.glAttachShader(program,fs);
        GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);
        int[] linked=new int[1];
        GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0);
        if(linked[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
        vertex=GLES20.glGetAttribLocation(program,"v");
        matrix=GLES20.glGetUniformLocation(program,"vp");
        start=GLES20.glGetUniformLocation(program,"a");
        axis=GLES20.glGetUniformLocation(program,"d");
        radius=GLES20.glGetUniformLocation(program,"r");
        color=GLES20.glGetUniformLocation(program,"tint");
    }

    void begin(float[] vp){
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(matrix,1,false,vp,0);
        GLES20.glEnableVertexAttribArray(vertex);
        GLES20.glVertexAttribPointer(vertex,3,GLES20.GL_FLOAT,false,0,vertices);
    }

    void draw(ArMeasure.Point a,ArMeasure.Point b,double r,boolean cable){
        float dx=(float)(b.x-a.x),dy=(float)(b.y-a.y),dz=(float)(b.z-a.z);
        if(dx*dx+dy*dy+dz*dz<1e-10f)return;
        GLES20.glUniform3f(start,(float)a.x,(float)a.y,(float)a.z);
        GLES20.glUniform3f(axis,dx,dy,dz);
        GLES20.glUniform1f(radius,(float)r);
        if(cable)GLES20.glUniform3f(color,.93f,.71f,.31f);
        else GLES20.glUniform3f(color,.40f,.74f,.87f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,WALL_VERTICES);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN,WALL_VERTICES,SIDES+2);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN,WALL_VERTICES+SIDES+2,SIDES+2);
    }

    void end(){GLES20.glDisableVertexAttribArray(vertex);}
}
