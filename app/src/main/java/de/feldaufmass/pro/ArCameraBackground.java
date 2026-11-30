package de.feldaufmass.pro;

import android.opengl.GLES20;
import android.opengl.GLES11Ext;
import com.google.ar.core.Frame;
import com.google.ar.core.Coordinates2d;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Draws the ARCore external camera texture on the GL thread. */
final class ArCameraBackground {
    private final FloatBuffer quad = buffer(-1,-1,1,-1,-1,1,1,1);
    private final FloatBuffer uv = buffer(0,0,1,0,0,1,1,1);
    private int texture, program;
    private static FloatBuffer buffer(float... values) {
        FloatBuffer b=ByteBuffer.allocateDirect(values.length*4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(values).position(0);
        return b;
    }
    int create() {
        int[] ids=new int[1];
        GLES20.glGenTextures(1,ids,0);
        texture=ids[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
        int vs=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 aPosition; attribute vec2 aUv; varying vec2 vUv; void main(){gl_Position=vec4(aPosition,0.0,1.0);vUv=aUv;}");
        int fs=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 vUv; uniform samplerExternalOES camera; void main(){gl_FragColor=texture2D(camera,vUv);}");
        program=GLES20.glCreateProgram();
        GLES20.glAttachShader(program,vs); GLES20.glAttachShader(program,fs);
        GLES20.glLinkProgram(program);
        int[] ok=new int[1]; GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,ok,0);
        GLES20.glDeleteShader(vs); GLES20.glDeleteShader(fs);
        if(ok[0]==0) throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
        return texture;
    }
    private static int shader(int type,String source) {
        int id=GLES20.glCreateShader(type);
        GLES20.glShaderSource(id,source); GLES20.glCompileShader(id);
        int[] ok=new int[1]; GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0) { String log=GLES20.glGetShaderInfoLog(id); GLES20.glDeleteShader(id); throw new IllegalStateException(log); }
        return id;
    }
    void draw(Frame frame) {
        if(frame.getTimestamp()==0) return;
        quad.position(0); uv.position(0);
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,quad,Coordinates2d.TEXTURE_NORMALIZED,uv);
        quad.position(0); uv.position(0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"camera"),0);
        int p=GLES20.glGetAttribLocation(program,"aPosition"),u=GLES20.glGetAttribLocation(program,"aUv");
        GLES20.glEnableVertexAttribArray(p); GLES20.glEnableVertexAttribArray(u);
        GLES20.glVertexAttribPointer(p,2,GLES20.GL_FLOAT,false,0,quad);
        GLES20.glVertexAttribPointer(u,2,GLES20.GL_FLOAT,false,0,uv);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        GLES20.glDisableVertexAttribArray(p); GLES20.glDisableVertexAttribArray(u);
        GLES20.glDepthMask(true); GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }
}
