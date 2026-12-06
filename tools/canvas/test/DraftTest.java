package dev.pixelforge.canvas.client;
public class DraftTest { public static void main(String[] a){
 CanvasDraft d=new CanvasDraft();
 int red=CanvasDraft.dyeArgb(14), blue=CanvasDraft.dyeArgb(11);
 d.apply(()->d.set(1,1,blue)); d.apply(()->d.fill(0,0,red));
 assert d.get(5,5)==red && d.get(1,1)==blue;
 d.undo(); assert d.get(5,5)==0; d.redo(); assert d.get(5,5)==red;
 d.apply(d::flipHorizontal); assert d.get(30,1)==blue;
 d.line(0,0,31,31,0xFF123456); assert d.get(10,10)==0xFF123456;
 assert !d.allDyes();
 assert d.disallowedColors(0xFFFF).isEmpty();
 assert CanvasDraft.dyeIndexOf(red)==14 && CanvasDraft.dyeIndexOf(0xFF123456)==-1;
 d.setColor(0xFF3AB3DA); assert Math.abs(CanvasDraft.hsvToRgb(d.hue,d.sat,d.val)-(d.color&0xFFFFFF))<=0x010101;
 d.setHsv(0.5f,0.5f,0.5f); int c=d.color; d.setColor(c); assert Math.abs(d.hue-0.5f)<0.01f;
 d.remember(red); d.remember(blue); d.remember(red); assert d.recent[0]==red && d.recent[1]==blue && d.recent[2]==0;
 int[] s=d.takeForSubmit(); assert d.isEmpty() && s.length==1024;
 System.out.println("ok");}}
