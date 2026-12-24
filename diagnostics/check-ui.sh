#!/usr/bin/env bash
# JVM-only test. No Android device, network, or live messages.
cd "$(dirname "$0")/.." || exit 1
set -eu
src="$PWD/app/src/main/java/com/oddsouls/dasha"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT

cd "$work"
mkdir -p android/{graphics,os,view/accessibility,widget} androidx/annotation
cat > android/graphics/Rect.java <<'EOF'
package android.graphics;
public class Rect {
 public int left,top,right,bottom;
 public boolean isEmpty(){return right<=left||bottom<=top;}
 public String flattenToString(){return lScreen();} public String lScreen(){return left+","+top+","+right+","+bottom;}
 public int width(){return right-left;} public boolean contains(int x,int y){return x>=left&&x<=right&&y>=top&&y<=bottom;} public int height(){return bottom-top;} public int centerX(){return (left+right)/2;}
 public int centerY(){return (top+bottom)/2;}
}
EOF
cat > android/os/Bundle.java <<'EOF'
package android.os;
public class Bundle{ public CharSequence text; public void putCharSequence(String key,CharSequence value){text=value;} }
EOF
cat > android/os/SystemClock.java <<'EOF'
package android.os;
public class SystemClock{public static long now; public static long uptimeMillis(){return now;}public static long elapsedRealtime(){return now;}}
EOF
cat > android/widget/Toast.java <<'EOF'
package android.widget;
public class Toast {public static int LENGTH_LONG=1;public static Toast makeText(Object context,String s,int duration){return new Toast();} public void show(){}}
EOF
echo 'package androidx.annotation; public @interface RequiresApi { int value(); }' > androidx/annotation/RequiresApi.java
echo 'package android; public final class R {public static final class id {public static final int accessibilityActionImeEnter = 94;}}' > android/R.java
cat > android/view/accessibility/AccessibilityNodeInfo.java <<'EOF'
package android.view.accessibility;
import android.os.Bundle;
import android.graphics.Rect;
import java.util.ArrayList;
public class AccessibilityNodeInfo {
 public static final int ACTION_CLICK=1,ACTION_FOCUS=2,ACTION_SET_TEXT=3,ACTION_SCROLL_FORWARD=4,ACTION_SCROLL_BACKWARD=5;
 public static final String ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE="txt";
 public String desc, text;
 public boolean editable, clickable, password;
 public int l,t,r,b,clicks,writes;
 public ArrayList<AccessibilityAction> actions=new ArrayList<>();
 public java.util.function.IntConsumer onAction;
 public static class AccessibilityAction {
  public static final AccessibilityAction ACTION_SCROLL_DOWN=new AccessibilityAction(93,"Scroll down");
  private final int id;private final String name;
  public AccessibilityAction(int id,String name){this.id=id;this.name=name;}
  public int getId(){return id;}public String getLabel(){return name;}
 }
 public java.util.List<AccessibilityAction> getActionList(){return actions;}
 public ArrayList<AccessibilityNodeInfo> children=new ArrayList<>();
 AccessibilityNodeInfo parent;
 public AccessibilityNodeInfo add(AccessibilityNodeInfo n){n.parent=this;children.add(n);return n;}
 public AccessibilityNodeInfo(String desc,boolean edit,int l,int t,int r,int b){this.desc=desc;this.editable=edit;this.l=l;this.t=t;this.r=r;this.b=b;}
 public AccessibilityNodeInfo(){this(null,false,0,0,1216,2640);}
 public boolean isLongClickable(){return "bubble".equals(resource);}
 public boolean isScrollable(){return false;}
 public boolean isEnabled(){return true;}
 public boolean isVisibleToUser(){return true;}
 public boolean isFocused(){return editable;}
 public boolean isPassword(){return password;}
 public boolean isEditable(){return editable;}
 public boolean isShowingHintText(){return false;}
 public boolean isClickable(){return clickable;}
 public boolean refresh(){return true;}
 public String getText(){return text;}
 public String getContentDescription(){return desc;}
 public String getHintText(){return null;}
 public static String pkg="com.openai.chatgpt";
 public String resource;
 public String getViewIdResourceName(){return resource;}
 public String getClassName(){if ("attachment_card".equals(resource))return "android.widget.ImageView";if ("preview_list".equals(resource))return "androidx.recyclerview.widget.RecyclerView";if ("search_result".equals(resource))return "android.view.ViewGroup";return desc==null && text!=null && text.startsWith("Тест")?"android.view.ViewGroup":"android.widget.TextView";}
 public String getPackageName(){return pkg;}
 public AccessibilityNodeInfo getParent(){return parent;}
 public int getWindowId(){return 3705;}
 public int getChildCount(){return children.size();}
 public AccessibilityNodeInfo getChild(int i){return children.get(i);}
 public void getBoundsInScreen(Rect a){a.left=l;a.top=t;a.right=r;a.bottom=b;}
 public boolean performAction(int op){if(op==ACTION_CLICK)clicks++;if(onAction!=null)onAction.accept(op);return true;}
 public boolean performAction(int op,Bundle bundle){if(op!=ACTION_SET_TEXT)return false;text=bundle.text.toString();writes++;return true;}
}
EOF
mkdir -p android/content
echo 'package android.content; public class Context {}' > android/content/Context.java
echo 'package android.os; public class BatteryManager{public static final int BATTERY_PROPERTY_CAPACITY=1;public int getIntProperty(int x){return 58;}}' > android/os/BatteryManager.java
echo 'package android.os; public class Looper{public static Looper getMainLooper(){return null;}}' > android/os/Looper.java
echo 'package android.os; public class Handler{public static Runnable task;public Handler(Looper l){} public void removeCallbacks(Object o){task=null;} public void postDelayed(Runnable r,long n){if(n<300000)task=r;}}' > android/os/Handler.java
mkdir -p android/accessibilityservice
echo 'package android.graphics;public class Path{public void moveTo(float x,float y){} public void lineTo(float x,float y){}}' >android/graphics/Path.java
echo 'package android.accessibilityservice;public class GestureDescription{public static class Builder{public Builder addStroke(StrokeDescription s){return this;}public GestureDescription build(){return new GestureDescription();}} public static class StrokeDescription{public StrokeDescription(Object p,int a,int b){}}}' >android/accessibilityservice/GestureDescription.java
echo 'package android.accessibilityservice; public class AccessibilityService {public static final int GLOBAL_ACTION_BACK=1;}' > android/accessibilityservice/AccessibilityService.java
echo 'package android.accessibilityservice; public class AccessibilityServiceInfo {public int flags; public static final int FLAG_INCLUDE_NOT_IMPORTANT_VIEWS=2;}' > android/accessibilityservice/AccessibilityServiceInfo.java
cat > Sim.java <<'EOF'
package com.oddsouls.dasha;
import android.view.accessibility.AccessibilityNodeInfo;
import android.os.SystemClock;
class ErrorLog { static void write(Object service, String message) {} }
class ReplyClipboardActivity {
 static void cancel() {}
 static void read(VoiceLaunchService svc,long time,boolean telegram,String expected,java.util.function.Consumer<String> done){
  done.accept(expected);
 }
}
class CompanionActivity { static void preview(Object c,Order o){} static void show(Object c){} }
class TelegramNotifications {
 static class Snapshot {
  java.util.List<TelegramUnread> messages=java.util.Collections.emptyList();
  String report(java.util.Set<TelegramUnread> reported){return "";}
  Runnable afterDelivery(Object service,java.util.Set<TelegramUnread> reported){return ()->{};}
 }
 static Snapshot snapshot(){return new Snapshot();}
}
class VoiceLaunchService extends android.content.Context {
 Runnable onBack;
 android.accessibilityservice.AccessibilityServiceInfo info=new android.accessibilityservice.AccessibilityServiceInfo();
 android.accessibilityservice.AccessibilityServiceInfo getServiceInfo(){return info;}
 void setServiceInfo(android.accessibilityservice.AccessibilityServiceInfo next){info=next;}
 void returnToChat(String pkg){}
 boolean performGlobalAction(int action){if(onBack==null)return false;onBack.run();return true;}
 java.util.List<android.view.accessibility.AccessibilityWindowInfo> getWindows(){return java.util.Collections.emptyList();}
 void beginExternal(long timeout){}
 static final String CHAT = "com.openai.chatgpt";
 static VoiceLaunchService instance; int taps; public boolean dispatchGesture(Object g,Object cb,Object h){taps++;return true;}
 static VoiceLaunchService connected(){return instance;}
 static boolean open(Object c,String s){return true;}
 static boolean unlocked(Object c){return true;}
 android.os.BatteryManager getSystemService(Object c){return new android.os.BatteryManager();}
 AccessibilityNodeInfo root=new AccessibilityNodeInfo();
 AccessibilityNodeInfo getRootInActiveWindow(){return root;}
}
class ResidentService { static boolean automatic(){return true;} }
class ChargeBridge{
 static Runnable pending;
 void post(Runnable r){pending=r;}
 void postDelayed(Runnable r,long delay){pending=r;}

 static ChargeSession current;
 static ChargeTreeReader tree;
 static ChargeBridge MAIN=new ChargeBridge();
 void removeCallbacks(Object o){}
 void postAtTime(Object o,Object s,long n){}
 static void finishTest(Object ctx,String message){tree=null;}
 static void finish(String message,boolean sent){tree=null;}
 static boolean unlocked(Object ctx){return true;}
 static void observed(Object ctx,ChargeSession s,ChargeMarker.Result result){
  s.observed(SystemClock.now,result);
  if(result==ChargeMarker.Result.MATCH)s.recognize(SystemClock.now,58);
 }
}
class Sim {
 static void attachments() throws Exception {
   var svc=new VoiceLaunchService();
   var root=svc.root;
   AccessibilityNodeInfo.pkg="com.android.filemanager";
   String name="000-Dasha-Test-6703.pdf";
   var picker=ShotPicker.downloads(svc,name);
   add(root,"id/title",100).text="Phone storage";
   var dl=add(root,"id/fileName",200);dl.text="Download";dl.clickable=true;
   picker.advance(new WindowUi(root));
   picker.advance(new WindowUi(root));
   assert dl.clicks==1;
   root.children.clear();
   add(root,"id/header",100).text="Download";
   var foreign=add(root,"id/fileName",200);foreign.text="foreign.pdf";foreign.clickable=true;
   picker.advance(new WindowUi(root)); assert foreign.clicks==0;
   var exact=add(root,"id/fileName",310);exact.text=name;exact.clickable=true;
   picker.advance(new WindowUi(root));assert exact.clicks==1;
   var done=add(root,"id/bt_finish",500);done.desc="Done";done.clickable=true;
   var hint=add(root,"id/tv_hint",550);hint.text="51.96 KB in total (2/100)";
   picker.advance(new WindowUi(root));assert done.clicks==0;
   hint.text="25.98 KB in total (1/100)";
   picker.advance(new WindowUi(root));assert done.clicks==1 && picker.selected();
   AccessibilityNodeInfo.pkg=VoiceLaunchService.CHAT;
   for(boolean file:new boolean[]{false,true}){
      root.children.clear();
      var p=new ShotPicker(svc,3705,name,file);
      var step=ShotPicker.class.getDeclaredField("step");step.setAccessible(true);step.setInt(p,7);
      var send=add(root,"send",300);send.desc="Send Message";send.clickable=true;
      var edit=add(root,"question",290);edit.editable=true;
      add(root,"voice",130).desc="Turn microphone on";
      var att=add(root,"attachment",200);att.desc="Remove";
      if(file){
        p.advance(new WindowUi(root));
        assert send.clicks==0;
        add(root,"old_pdf",50).text=name;
        var card=add(root,"attachment_card",185);
        card.desc="Attachment";
        card.b=285;
        String stem=name.substring(0,name.length()-4);
        att.desc="Remove "+stem;
        add(card,"filename",195).text=stem;
        var icon=add(card,"document_type",190);
        icon.desc="TXT";
        p.advance(new WindowUi(root));
        assert send.clicks==0;
        icon.desc="PDF";
      }
      for(int i=0;i<5;i++)p.advance(new WindowUi(root));
      assert send.clicks==1 && p.sent() && edit.writes==(file?0:1);
      root.children.remove(att);assert p.advance(new WindowUi(root))==null;
   }
   System.out.println("Picker: rejects other files and multiple selection, one send per captioned screenshot and PDF: OK");
 }

 static AccessibilityNodeInfo add(AccessibilityNodeInfo parent,String tag,int y){
  var node=parent.add(new AccessibilityNodeInfo(null,false,50,y,1160,y+100));
  node.resource=tag;return node;
 }
 static String answer;
 static void deep() {
  VoiceLaunchService svc=new VoiceLaunchService();
  AccessibilityNodeInfo.pkg=DeepSeekFlow.PACKAGE;
  var list=add(svc.root,"chat_message_list",0);
  var old=add(list,"bubble",10);add(old,"text",25).text="Старый";
  var oldButton=add(old,"old",130);oldButton.clickable=true;add(oldButton,"child",130).desc="Copy";
  var bar=add(svc.root,"chat_input_bar",2023);
  var field=add(bar,"editor",2100);field.editable=true;field.text="Type a message";
  DeepSeekFlow.start(svc,"про новости",null,(m,ok)->answer=m);
  ChargeBridge.pending.run();
  assert field.text.equals("про новости") && field.writes==1;
  var send=add(bar,"chat_send",2400);send.clickable=true;
  ChargeBridge.pending.run(); assert send.clicks==1;
  for(int i=0;i<8;i++)ChargeBridge.pending.run();
  assert send.clicks==1 && oldButton.clicks==0;
  bar.children.remove(send);field.text="";ChargeBridge.pending.run();
  assert oldButton.clicks==0 && answer==null;
  var mine=add(list,"bubble",550);add(mine,"text",555).text="про новости";ChargeBridge.pending.run();
  assert oldButton.clicks==0 && answer==null;
  var reply=add(add(list,"layout",740),"bubble",750);
  add(reply,"thought",750).text="Thought for 2 seconds";
  add(add(reply,"content",755),"text",760).text="Новый ответ";
  ChargeBridge.pending.run();
  assert answer==null;
  var btn=add(reply,"button",890);btn.clickable=true;add(add(btn,"icon",890),"label",891).desc="Copy";ChargeBridge.pending.run();
  assert answer.equals("Ответ DeepSeek. Новый ответ") && oldButton.clicks==0 && btn.clicks==1;
  field.text="Черновик";DeepSeekFlow.start(svc,"Привет",null,(m,ok)->answer=m);
  ChargeBridge.pending.run();assert field.text.equals("Черновик") && answer.contains("черновик");
  System.out.println("DeepSeek exact text, one click, stale reply blocked, verified Copy, draft preserved: OK");
 }

 static void telegramPreviews() {
  AccessibilityNodeInfo.pkg=CompanionFlow.TELEGRAM;
  VoiceLaunchService svc=new VoiceLaunchService();
  var list=svc.root;
  add(list,"search",230).desc="Search Chats";
  var row=add(list,"chat",720);
  row.actions.add(new AccessibilityNodeInfo.AccessibilityAction(101,"Chat Preview"));
  var preview=new AccessibilityNodeInfo();
  var header=add(preview,"header",250);
  add(header,"portrait",255).desc="Profile photo";
  add(header,"title",270).text="Чат примера";
  add(header,"subtitle",301).text="online";
  var messages=add(preview,"preview_list",250);
  messages.b=1480;
  add(messages,"already_read",400).text="Ранее прочитано\nReceived at 09:58";
  add(messages,"divider",650).text="Unread Messages";
  var messageWrapper=add(messages,"message_wrapper",830);
  var last=add(messageWrapper,"incoming",850);
  last.text="Новое сообщение\nReceived at 09:59Reactions: 👍 1";
  var menu=add(preview,"menu",1600);
  menu.clickable=true;
  add(menu,"mark",1630).text="Mark as read";
  row.onAction=op->{if(op==101)svc.root=preview;};
  svc.onBack=()->svc.root=list;
  menu.onAction=op->{if(op==AccessibilityNodeInfo.ACTION_CLICK)svc.root=list;};
  String[] result={null};Runnable[] after={null};
  TelegramInbox.start(svc,(message,success)->{assert success;result[0]=message;},mark->after[0]=mark);
  for(int i=0;i<3;i++)ChargeBridge.pending.run();
  assert result[0].contains("Чат «Чат примера»") && result[0].contains("Новое сообщение");
  assert !result[0].contains("Ранее прочитано") && !result[0].contains("Reactions");
  assert after[0]!=null && menu.clicks==0 && svc.info.flags==0;
  after[0].run();
  for(int i=0;i<3;i++)ChargeBridge.pending.run();
  assert menu.clicks==1;
  TelegramInbox.start(svc,(message,success)->{},mark->after[0]=mark);
  for(int i=0;i<3;i++)ChargeBridge.pending.run();
  last.text="Изменённый текст\nReceived at 10:03";
  after[0].run();
  for(int i=0;i<3;i++)ChargeBridge.pending.run();
  assert menu.clicks==1;
  messages.actions.add(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,"Scroll forward"));
  after[0]=null;
  TelegramInbox.start(svc,(message,success)->{assert success;result[0]=message;},mark->after[0]=mark);
  for(int i=0;i<3;i++)ChargeBridge.pending.run();
  assert result[0].contains("Изменённый текст") && after[0]==null && menu.clicks==1;
  AccessibilityNodeInfo.pkg=VoiceLaunchService.CHAT;
  System.out.println("Telegram preview: unread divider, mark after delivery, changed and partial previews left unread: OK");
 }

 static void telegramHistory() {
  VoiceLaunchService svc=new VoiceLaunchService();
  AccessibilityNodeInfo.pkg=CompanionFlow.TELEGRAM;
  var root=svc.root;
  add(root,"chat_title",150).text="Хайтэк+";
  var list=root.add(new AccessibilityNodeInfo(null,false,0,320,1216,2280));
  list.resource="preview_list";
  add(list,"date_before",350).text="23 декабря";
  add(list,"already_read",460).text="Прочитано ранее\nReceived at 09:56";
  add(list,"date",600).text="December 24";
  add(list,"divider",720).text="Unread Messages";
  add(list,"incoming",850).text="Первое новое\nReceived at 09:58";
  add(list,"incoming",1050).text="Второе сообщение прообраз\nReceived at 09:59Reactions: 👍 1";
  var search=add(root,"search",170);search.desc="Search";search.clickable=true;
  var cursor=new TelegramNavigator.Cursor("Хайтэк Плюс");
  String[] result={null};
  TelegramNavigator.start(svc,cursor,TelegramNavigator.Mode.OPEN,null,(m,ok)->{assert ok;result[0]=m;});
  ChargeBridge.pending.run();
  assert result[0].contains("Хайтэк+") && cursor.first.text.equals("Первое новое");
  TelegramNavigator.start(svc,cursor,TelegramNavigator.Mode.FIRST,null,(m,ok)->{assert ok;result[0]=m;});
  ChargeBridge.pending.run();
  assert result[0].equals("24 декабря. Первое новое");
  TelegramNavigator.start(svc,cursor,TelegramNavigator.Mode.NEXT,null,(m,ok)->{assert ok;result[0]=m;});
  ChargeBridge.pending.run();
  assert result[0].equals("24 декабря. Второе сообщение прообраз");
  for(String expected:new String[]{"24 декабря. Первое новое","23 декабря. Прочитано ранее"}){
    TelegramNavigator.start(svc,cursor,TelegramNavigator.Mode.PREVIOUS,null,(m,ok)->{assert ok;result[0]=m;});
    ChargeBridge.pending.run();
    assert result[0].equals(expected);
  }
  var field=add(root,"search_field",173);field.editable=true;field.desc="Search";
  add(root,"search_result_marker",1580).desc="Next search result";
  TelegramNavigator.start(svc,cursor,TelegramNavigator.Mode.FIND,"прообраз",(m,ok)->{assert ok;result[0]=m;});
  ChargeBridge.pending.run();
  assert field.text.equals("прообраз");
  ChargeBridge.pending.run();
  assert result[0].equals("24 декабря. Второе сообщение прообраз");
  var extra=svc.root.add(new AccessibilityNodeInfo(null,false,0,50,1216,200));
  extra.resource="preview_list";
  var history=TelegramHistory.read(new WindowUi(svc.root),new java.util.HashMap<>(),java.time.LocalDate.now());
  assert history!=null && history.messages.size()==3 && history.list==list;
  list.resource="flat_messages";
  svc.root.children.remove(extra);
  var flat=TelegramHistory.read(new WindowUi(svc.root),new java.util.HashMap<>(),java.time.LocalDate.now());
  assert flat!=null && flat.messages.size()==3 && flat.messages.get(2).report().startsWith("24 декабря.");
  assert svc.info.flags==0;
  assert "23 декабря".equals(TelegramHistory.date("Yesterday",java.time.LocalDate.of(2026,12,24)));
  assert TelegramHistory.date("32 декабря",java.time.LocalDate.of(2026,12,24))==null;
  AccessibilityNodeInfo.pkg=VoiceLaunchService.CHAT;
  System.out.println("Telegram history: select, first unread, previous and next, scoped search, dates first: OK");
 }

 static void testVoiceDraft(VoiceLaunchService svc,boolean telegram,boolean edited) {
  AccessibilityNodeInfo.pkg=telegram?CompanionFlow.TELEGRAM:"com.google.android.googlequicksearchbox";
  var root=svc.root=new AccessibilityNodeInfo();
  boolean[] result={false};
  if(telegram){
   root.add(new AccessibilityNodeInfo("New Group",false,100,300,800,400));
   root.add(new AccessibilityNodeInfo("Contacts",false,100,400,800,500));
   var saved=root.add(new AccessibilityNodeInfo("Saved Messages",false,100,500,800,600));
   saved.clickable=true;
   CompanionFlow.startSaved(svc,"Тест",(message,ok)->result[0]=ok);
   android.os.Handler.task.run();
   assert saved.clicks==1;
   root.children.clear();
   root.add(new AccessibilityNodeInfo("Saved Messages",false,100,70,900,165));
  }else CompanionFlow.askGemini(svc,"Тест",(message,ok)->result[0]=ok);
  var field=root.add(new AccessibilityNodeInfo(telegram?"Message":"Ask Gemini",true,100,2200,900,2350));
  if(!telegram)field.resource="com.google.android.googlequicksearchbox:id/assistant_robin_input";
  var send=root.add(new AccessibilityNodeInfo(telegram?"Send":"Отправить",false,950,2200,1080,2350));
  send.clickable=true;
  field.text="Черновик";
  android.os.Handler.task.run();
  assert field.writes==1 && field.text.equals("Тест") && send.clicks==0;
  if(edited){
   field.text="Новая реплика";
   android.os.Handler.task.run();
   assert field.writes==1 && field.text.equals("Новая реплика") && send.clicks==0;
   assert !result[0] && !CompanionFlow.active();
   return;
  }
  android.os.Handler.task.run();
  assert send.clicks==1;
  field.text="";
  var response=root.add(new AccessibilityNodeInfo("",false,100,1250,900,1380));
  response.text=telegram?"Тест":"Готово";
  if(!telegram)root.add(new AccessibilityNodeInfo("Скопировать",false,100,1500,250,1600)).clickable=true;
  android.os.Handler.task.run();
  if(!telegram){SystemClock.now+=2200;android.os.Handler.task.run();}
  assert result[0] && send.clicks==1 && !CompanionFlow.active();
 }
 static void testVoiceComposer(VoiceLaunchService svc, boolean restored, boolean edited) {
  AccessibilityNodeInfo.pkg=VoiceLaunchService.CHAT;
  var root=svc.root=new AccessibilityNodeInfo();
  var voice=root.add(new AccessibilityNodeInfo("Turn microphone off",false,800,2300,890,2450));
  var field=root.add(new AccessibilityNodeInfo(null,true,98,1001,1118,1570));
  field.add(new AccessibilityNodeInfo("Message",false,98,1001,1118,1570));
  var send=root.add(new AccessibilityNodeInfo(null,false,992,1591,1160,1759));
  send.clickable=true;
  var label=send.add(new AccessibilityNodeInfo("Dictate",false,1034,1633,1118,1717));
  var session=new ChargeSession(SystemClock.now,ChargeSession.Kind.RELAY,"Owned setup",root.getWindowId(),sent -> {});
  var reader=new ChargeTreeReader(svc,session);
  ChargeBridge.tree=reader;

  if (restored) {
   field.text="Owned setup";
   reader.resumeDraft();
  } else {
   reader.run();
   assert field.writes==1 && "Owned setup".equals(field.text) && send.clicks==0;
  }
  root.children.remove(voice);
  if (edited)field.text="Owned setup with a user edit";
  label.desc="Send Message";
  reader.run();
  reader.run();
  assert ChargeBridge.tree==null;
  assert send.clicks==(edited?0:1);
  assert field.writes==(restored?0:1);
 }

 public static void main(String[] args) {
 try { attachments(); } catch(Exception e){throw new RuntimeException(e);} deep(); telegramPreviews(); telegramHistory(); AccessibilityNodeInfo.pkg=VoiceLaunchService.CHAT;
  VoiceLaunchService svc=new VoiceLaunchService();
  AccessibilityNodeInfo home=svc.root;
  AccessibilityNodeInfo top=home.add(new AccessibilityNodeInfo(null,false,978,175,1146,343));
  top.clickable=true;
  top.add(new AccessibilityNodeInfo("Start a voice conversation",false,1024,221,1100,297));
  AccessibilityNodeInfo bottom=home.add(new AccessibilityNodeInfo(null,false,964,2095,1132,2263));
  bottom.clickable=true;
  bottom.add(new AccessibilityNodeInfo("Dictation",false,1006,2137,1090,2221));
  var ime=new AccessibilityNodeInfo(null,true,16,1670,1010,1810);
  ime.actions.add(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.accessibilityActionImeEnter,"Search"));
  assert !WindowUi.imeSend(ime);
  ime.actions.clear();
  ime.actions.add(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.accessibilityActionImeEnter,"Отправить"));
  assert WindowUi.imeSend(ime);
  ime.password=true;
  assert !WindowUi.imeSend(ime);
  var geminiRoot=new AccessibilityNodeInfo();
  var geminiWrapper=add(geminiRoot,"assistant_robin_input_send_button_compose",1800);
  var child=add(geminiWrapper,"send_child",1810);
  child.clickable=true;
  assert new WindowUi(geminiRoot).controlById("assistant_robin_input_send_button_compose")==child;
  var second=add(geminiWrapper,"other",1850);
  second.clickable=true;
  assert new WindowUi(geminiRoot).controlById("assistant_robin_input_send_button_compose")==null;
  System.out.println("Editor Send: labelled only, password blocked, Compose geminiWrapper and ambiguous controls: OK");
  WindowUi screen=new WindowUi(home);
  if(screen.voiceStart()!=top || !screen.valid(svc,top)) throw new AssertionError("Vivo voice control");
  System.out.println("OK: Vivo toolbar voice label resolves to its clickable parent, ignoring dictation");
  svc.root=new AccessibilityNodeInfo();
  ChargeSession s=new ChargeSession(0,ChargeSession.Kind.BATTERY,null);
  ChargeTreeReader reader=new ChargeTreeReader(svc,s);
  ChargeBridge.tree=reader;
  var root=svc.root;
  var wrapper=root;
  for(int i=0;i<60;i++)wrapper=wrapper.add(new AccessibilityNodeInfo());
  for(int i=0;i<550;i++)wrapper.add(new AccessibilityNodeInfo());
  var search=root.add(new AccessibilityNodeInfo("Search",true,0,50,1200,260));
  search.text="existing text";
  var voice=root.add(new AccessibilityNodeInfo("Turn microphone off",false,803,2346,887,2430));
  var hint=root.add(new AccessibilityNodeInfo("Ask ChatGPT",false,245,2350,726,2426));
  var field=root.add(new AccessibilityNodeInfo(null,true,245,2304,726,2472));
  field.add(new AccessibilityNodeInfo("Message",false,245,2350,726,2426));
  var button=root.add(new AccessibilityNodeInfo());
  button.clickable=true;
  var label=button.add(new AccessibilityNodeInfo("Stop",false,700,2200,800,2300));
  reader.run();
  assert field.writes==0 && button.clicks==0;
  label.desc="Dictate";SystemClock.now=600;
  reader.run();
  assert field.writes==1 && field.text.equals(s.marker.prompt()) && button.clicks==0;
  root.children.remove(hint);field.children.clear();
  reader.run();
  assert button.clicks==0;
  label.desc="Send message"; reader.run();reader.run();
  assert button.clicks==1;
  field.text=null;root.add(hint);label.desc="Stop";
  root.add(new AccessibilityNodeInfo()).text="🟪"+s.marker.row(0)+"🟪";
  root.add(new AccessibilityNodeInfo()).text="🟪"+s.marker.row(1)+"🟪";
  reader.run();
  assert field.writes==1;
  SystemClock.now=1300;label.desc="Dictate";reader.run();
  assert field.writes==2 && field.text.equals(s.answer);
  label.desc="Send";reader.run();reader.run();
  assert button.clicks==2 && search.writes==0 && ChargeBridge.tree==null;
  System.out.println("OK: 60 wrappers, 550 history nodes, 2 editors, Stop, late Send, 2 writes + 2 clicks, unrelated draft preserved");
  testVoiceComposer(svc, false, false);
  testVoiceComposer(svc, true, false);
  testVoiceComposer(svc, true, true);
  System.out.println("OK: voice controls hidden by composer, late Send, restored setup, modified draft preserved");
  VoiceLaunchService.instance=svc;
  for (int test=0;test<4;test++){
   boolean tg=test<3;
   AccessibilityNodeInfo.pkg=tg?CompanionFlow.TELEGRAM:CompanionFlow.GEMINI;
   root=svc.root=new AccessibilityNodeInfo();
   var title=root.add(new AccessibilityNodeInfo(tg?"Анна":"Gemini",false,20,50,900,165));
   var input=root.add(new AccessibilityNodeInfo(tg?"Сообщение":"Ask Gemini",true,100,2200,900,2350));
   var send=root.add(new AccessibilityNodeInfo("Send",false,950,2200,1080,2350));
   send.clickable=true;
   if(test==1) input.text="Мой черновик";
   CompanionFlow.start(svc,new Order(tg,"Анна","Привет"),false);
   android.os.Handler.task.run();
   if(test==1){assert !CompanionFlow.active() && send.clicks==0 && input.writes==0;continue;}
   assert input.writes==1 && send.clicks==0;
   input.desc=null;
   if(test==2)title.desc="Другая Анна";
   android.os.Handler.task.run();
   if(test==2){assert !CompanionFlow.active() && send.clicks==0;continue;}
   assert send.clicks==1;
   input.text="";
   input.desc=tg?"Сообщение":"Ask Gemini";
   var ans=root.add(new AccessibilityNodeInfo("",false,20,1450,900,1660));
   ans.text=tg?"Ответ\nПолучено сегодня в 13:15":"Ответ";
   if (!tg)root.add(new AccessibilityNodeInfo("Copy response",false,100,1800,250,1950));
   android.os.Handler.task.run();
   SystemClock.now+=2200;
   android.os.Handler.task.run();
   assert !CompanionFlow.active() && send.clicks==1 && "Ответ".equals(CompanionFlow.reply);
  }
  System.out.println("OK: Telegram and Gemini, one send, response, changed header aborted, existing draft preserved");
  for(boolean telegram:new boolean[]{true,false}){
   testVoiceDraft(svc,telegram,false);
   testVoiceDraft(svc,telegram,true);
  }
  for(boolean duplicate:new boolean[]{false,true}){
    AccessibilityNodeInfo.pkg=CompanionFlow.TELEGRAM;
    root=svc.root=new AccessibilityNodeInfo();
    var queryField=root.add(new AccessibilityNodeInfo("Search Chats",true,45,190,1180,337));
    var nav=new TelegramSearch("Тест");
    var order=new Order(true,"Тест","Проба");
    svc.taps=0;
    for(int i=0;i<2;i++){
      var ui=new WindowUi(root);
      assert !nav.ready(svc,ui,new CompanionPage(ui,order,false));
    }
    assert queryField.text.equals("Тест");
    root.add(new AccessibilityNodeInfo(null,false,0,511,1216,721)).text="Тест";
    if(duplicate)root.add(new AccessibilityNodeInfo(null,false,0,725,1216,910)).text="Тест";
    root.add(new AccessibilityNodeInfo(null,false,0,920,1216,1000)).text="Global search";
    root.add(new AccessibilityNodeInfo(null,false,0,1000,1216,1230)).text="Тест, @other";
    for(int i=0;i<3;i++){
      SystemClock.now+=250;
      var ui=new WindowUi(root);
      assert !nav.ready(svc,ui,new CompanionPage(ui,order,false));
    }
    assert svc.taps==(duplicate?0:1);
    root.children.clear();
    var header=root.add(new AccessibilityNodeInfo("Чужой чат",false,90,120,1000,280));
    root.add(new AccessibilityNodeInfo("Message",true,60,2200,900,2400));
    var ui=new WindowUi(root);
    assert !nav.ready(svc,ui,new CompanionPage(ui,order,false));
    header.desc="Тест";
    assert nav.ready(svc,ui,new CompanionPage(ui,order,false))==!duplicate;
  }
  System.out.println("Local title navigation, duplicate, global results, wrong header: OK");
  for (int scenario=0;scenario<3;scenario++) {
    AccessibilityNodeInfo.pkg=CompanionFlow.TELEGRAM;
    root=svc.root=new AccessibilityNodeInfo();
    var query=root.add(new AccessibilityNodeInfo("Search Chats",true,45,190,1180,337));
    CompanionFlow.sendChat(svc,"Ирине Герде","окей",true,(message,ok)->{});
    svc.taps=0;
    for (int i=0;i<2;i++) android.os.Handler.task.run();
    assert query.text.equals("ирина герд");
    var target=root.add(new AccessibilityNodeInfo(null,false,0,511,1216,721));
    target.resource="search_result";
    target.text="Ирина Герда";
    if(scenario==1){
      var duplicate=root.add(new AccessibilityNodeInfo(null,false,0,725,1216,910));
      duplicate.resource="search_result";
      duplicate.text="Ирина Герде";
    }
    root.add(new AccessibilityNodeInfo(null,false,0,920,1216,1000)).text="Global search";
    var global=root.add(new AccessibilityNodeInfo(null,false,0,1000,1216,1230));
    global.resource="search_result";
    global.text="Ирина Герда, @other";
    android.os.Handler.task.run();
    SystemClock.now+=250;
    if(CompanionFlow.active()) android.os.Handler.task.run();
    assert svc.taps==(scenario==1?0:1);
    root.children.clear();
    root.add(new AccessibilityNodeInfo(scenario==2?"Ирина Герде":"Ирина Герда",false,90,120,1000,280));
    var input=root.add(new AccessibilityNodeInfo("Message",true,60,2200,900,2400));
    var send=root.add(new AccessibilityNodeInfo("Send",false,950,2200,1080,2350));
    send.clickable=true;
    for(int i=0;i<3 && CompanionFlow.active();i++)android.os.Handler.task.run();
    if(scenario==0)assert send.clicks==1 && "окей".equals(input.text);
    else assert send.clicks==0 && input.writes==0;
    CompanionFlow.cancel("End of simulation");
  }
  System.out.println("Spoken Telegram reply: inflection, exactly one send, ambiguity and changed title blocked: OK");
  System.out.println("OK: voice request, Saved Messages and Gemini, verified draft replacement before single send");
 }
}
EOF
echo 'package android.view.accessibility; public class AccessibilityWindowInfo { public static int TYPE_APPLICATION=1,TYPE_INPUT_METHOD=2;public int getType(){return 1;} public int getId(){return 0;} public CharSequence getTitle(){return null;} public void getBoundsInScreen(android.graphics.Rect r){} public AccessibilityNodeInfo getRoot(){return null;} }' >android/view/accessibility/AccessibilityWindowInfo.java
javac -encoding UTF-8 -d . $(find android androidx -name '*.java') Sim.java "$src"/{ShotPicker,DeepSeekFlow,TelegramSearch,TelegramRecipient,TelegramInbox,TelegramPreview,TelegramUnread,TelegramHistory,TelegramNavigator,AppEditor,ChargeMarker,ChargeSession,ChargeExchange,ChargeTreeReader,Order,ReplyTracker,CompanionFlow,CompanionPage,WindowUi,VoicePolicy}.java
java -ea -cp . com.oddsouls.dasha.Sim
