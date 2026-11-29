package de.feldaufmass.pro;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ScrollView;
final class WorkspaceStyle {
 private WorkspaceStyle(){}
 static int dp(Context context,int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
 static ScrollView scroll(Context context){ScrollView view=new ScrollView(context);configurePanelScrollbar(view);return view;}
 static void configurePanelScrollbar(ScrollView scroll){
  Context context=scroll.getContext();
  scroll.setVerticalScrollBarEnabled(true);
  scroll.setScrollbarFadingEnabled(true);
  scroll.setScrollBarDefaultDelayBeforeFade(550);
  scroll.setScrollBarFadeDuration(250);
  scroll.setScrollBarSize(dp(context,2));
  scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
  scroll.setPadding(scroll.getPaddingLeft(),scroll.getPaddingTop(),scroll.getPaddingRight()+dp(context,3),scroll.getPaddingBottom());
  if(android.os.Build.VERSION.SDK_INT>=29){
   GradientDrawable thumb=new GradientDrawable();
   thumb.setColor(0x9928d5c7);thumb.setCornerRadius(dp(context,2));
   thumb.setSize(dp(context,2),dp(context,24));
   scroll.setVerticalScrollbarThumbDrawable(thumb);
   scroll.setVerticalScrollbarTrackDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
  }
 }
 static android.graphics.drawable.Drawable panelGlow(Context context){
  return new android.graphics.drawable.Drawable(){
   final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   @Override public void draw(android.graphics.Canvas canvas){
    android.graphics.Rect r=getBounds();if(r.isEmpty())return;
    float edge=Math.min(dp(context,12),Math.min(r.width(),r.height())/3f);
    if(edge<=0)return;
    p.setColor(Color.BLACK);canvas.drawRect(r,p);
    int[] colors={0x3028d5c7,0x0928d5c7,0x0028d5c7};
    float[] stops={0,.42f,1};
    p.setShader(new android.graphics.LinearGradient(r.left,r.top,r.left+edge,r.top,colors,stops,android.graphics.Shader.TileMode.CLAMP));canvas.drawRect(r.left,r.top,r.left+edge,r.bottom,p);
    p.setShader(new android.graphics.LinearGradient(r.right,r.top,r.right-edge,r.top,colors,stops,android.graphics.Shader.TileMode.CLAMP));canvas.drawRect(r.right-edge,r.top,r.right,r.bottom,p);
    p.setShader(new android.graphics.LinearGradient(r.left,r.top,r.left,r.top+edge,colors,stops,android.graphics.Shader.TileMode.CLAMP));canvas.drawRect(r.left,r.top,r.right,r.top+edge,p);
    p.setShader(new android.graphics.LinearGradient(r.left,r.bottom,r.left,r.bottom-edge,colors,stops,android.graphics.Shader.TileMode.CLAMP));canvas.drawRect(r.left,r.bottom-edge,r.right,r.bottom,p);p.setShader(null);
   }
   @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
   @Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}
   @Override public int getOpacity(){return android.graphics.PixelFormat.OPAQUE;}
  };
 }
 static android.graphics.drawable.Drawable roundedPanelGlow(Context context){
  return new android.graphics.drawable.Drawable(){
   final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   final android.graphics.RectF frame=new android.graphics.RectF();
   @Override public void draw(android.graphics.Canvas canvas){
    frame.set(getBounds());if(frame.isEmpty())return;
    float density=context.getResources().getDisplayMetrics().density;
    float stroke=Math.max(1f,.8f*density),radius=7*density;
    frame.inset(stroke/2,stroke/2);
    p.setShader(null);p.setStyle(android.graphics.Paint.Style.FILL);p.setColor(0xff020504);
    canvas.drawRoundRect(frame,radius,radius,p);
    float edge=Math.min(9*density,Math.min(frame.width(),frame.height())/3);
    if(edge>0){
     p.setStyle(android.graphics.Paint.Style.STROKE);
     for(int k=0;k<12;k++){
      float inset=edge*k/12f;
      android.graphics.RectF inner=new android.graphics.RectF(frame);inner.inset(inset,inset);
      p.setStrokeWidth(edge/12f+0.5f);
      p.setColor(android.graphics.Color.argb(Math.round(42*(1-k/12f)*(1-k/12f)),40,213,199));
      canvas.drawRoundRect(inner,Math.max(0,radius-inset),Math.max(0,radius-inset),p);
     }
    }
    p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(0xff33746d);
    canvas.drawRoundRect(frame,radius,radius,p);
   }
   @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
   @Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}
   @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
  };
 }

}
