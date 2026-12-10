package com.iritech.irissample;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

/** Boxes are already upright; preview and overlay share the same stretched viewport. */
final class GroupFaceOverlayView extends View {
    private List<Rect> boxes=Collections.emptyList();
    private List<String> labels=Collections.emptyList();
    private List<Integer> colors=Collections.emptyList();
    private int imageWidth=1,imageHeight=1;private boolean mirror;
    GroupFaceOverlayView(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void clear(){boxes=Collections.emptyList();invalidate();}
    void show(List<Rect> boxes,List<String> labels,List<Integer> colors,int width,int height,boolean mirror){
        this.boxes=boxes;this.labels=labels;this.colors=colors;imageWidth=width;imageHeight=height;this.mirror=mirror;invalidate();
    }
    static RectF map(Rect b,int iw,int ih,int vw,int vh,boolean mirror){
        float left=mirror?iw-b.right:b.left,right=mirror?iw-b.left:b.right;
        return new RectF(left*vw/iw,b.top*vh/(float)ih,right*vw/iw,b.bottom*vh/(float)ih);
    }
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeWidth(4);p.setTextSize(FeatureUi.dp(getContext(),14));
        for(int i=0;i<boxes.size();i++){
            RectF r=map(boxes.get(i),imageWidth,imageHeight,getWidth(),getHeight(),mirror);
            p.setColor(colors.get(i));p.setStyle(Paint.Style.STROKE);canvas.drawRect(r,p);p.setStyle(Paint.Style.FILL);
            canvas.drawText(labels.get(i),Math.max(0,r.left),Math.max(p.getTextSize(),r.top),p);
        }
    }
}
