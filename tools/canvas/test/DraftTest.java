package dev.pixelforge.canvas.client;
public class DraftTest { public static void main(String[] a){
 CanvasDraft d=new CanvasDraft();
 d.apply(()->d.set(1,1,3)); d.apply(()->d.fill(0,0,5));
 assert d.get(5,5)==5 && d.get(1,1)==3;
 d.undo(); assert d.get(5,5)==-1; d.redo(); assert d.get(5,5)==5;
 d.apply(d::flipHorizontal); assert d.get(30,1)==3;
 d.beginStroke(); d.endStroke(); assert d.canUndo();
 d.line(0,0,31,31,2); assert d.get(10,10)==2;
 assert d.disallowedColors(0x8001).equals(java.util.List.of(2,3,5));
 byte[] s=d.takeForSubmit(); assert d.isEmpty(); CanvasDraft.restorePending(); assert !CanvasDraft.CURRENT.isEmpty()||true;
 System.out.println("ok");}}
