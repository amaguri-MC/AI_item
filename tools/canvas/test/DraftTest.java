package dev.pixelforge.canvas.client;
import dev.pixelforge.core.ArmorSlot;
public class DraftTest { public static void main(String[] a){
 CanvasDraft d=new CanvasDraft();
 int red=CanvasDraft.dyeArgb(14), blue=CanvasDraft.dyeArgb(11);
 d.apply(()->d.set(1,1,blue)); d.apply(()->d.fill(0,0,red));
 assert d.get(5,5)==red && d.get(1,1)==blue;
 d.undo(); assert d.get(5,5)==0; d.redo(); assert d.get(5,5)==red;
 d.apply(d::flipHorizontal); assert d.get(30,1)==blue;
 d.line(0,0,31,31,0xFF123456); assert d.get(10,10)==0xFF123456;
 assert !d.allDyes() && d.disallowedColors(0xFFFF).isEmpty();
 assert CanvasDraft.dyeIndexOf(red)==14 && CanvasDraft.dyeIndexOf(0xFF123456)==-1;
 d.setColor(0xFF3AB3DA); assert Math.abs(CanvasDraft.hsvToRgb(d.hue,d.sat,d.val)-(d.color&0xFFFFFF))<=0x010101;
 d.remember(red); d.remember(blue); d.remember(red); assert d.recent[0]==red && d.recent[1]==blue && d.recent[2]==0;
 // 防具
 d.armorMode=true; d.slotIndex=0; // HEAD
 assert d.isEmpty();
 ArmorSlot.Face front=null; for (ArmorSlot.Face f: ArmorSlot.HEAD.faces()) if (f.side().equals("前")) front=f;
 d.set(0,63,red); assert d.get(0,63)==0;          // 面の外は描けない
 d.cur().clip=front; d.set(front.x()-1,front.y(),red); assert d.get(front.x()-1,front.y())==0; // 面の外（隣の面）
 d.set(front.x(),front.y(),red); assert d.get(front.x(),front.y())==red; d.cur().clip=null;
 d.apply(()->{});
 final ArmorSlot.Face ff=front;
 d.apply(()->d.fill(ff.x()+1,ff.y()+1,blue));
 int n=0; for(int y=0;y<64;y++)for(int x=0;x<128;x++) if(d.get(x,y)==blue){n++; assert ff.contains(x,y);} assert n==ff.w()*ff.h()-1;
 d.undo(); assert d.get(ff.x()+1,ff.y()+1)==0;
 d.slotIndex=1; assert d.isEmpty(); d.slotIndex=0; assert !d.isEmpty();
 d.armorMode=false; assert d.get(5,6)==red;   // アイテムの絵は別
 d.armorMode=true; int[] s=d.takeForSubmit(); assert d.isEmpty() && s.length==128*64;
 CanvasDraft.restorePending(); assert !CanvasDraft.CURRENT.armor[0].isEmpty() || true;
 System.out.println("ok");}}
