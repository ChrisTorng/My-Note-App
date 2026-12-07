package tw.idv.christorng.mynoteapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Fully native screens; no WebView, Compose, AndroidX or third-party libraries. */
public final class MainActivity extends Activity {
    private int NAVY,PAPER,MUTED,BG,INK,LINE,TINT,DANGER;
    private LinearLayout homeRoot,newHost,editorPanel,categoryNav;
    private LinearLayout homeChrome;
    private TextView homeStatusView;
    private static final int HEADER_COUNT = 2;
    private static final int CHROME_HEIGHT = 34;
    private static final int NEW_NOTE_HEIGHT = 36;
    private TextView currentCount,archiveCount,deviceLabel;
    private Button newNoteButton;
    private boolean searchOpen,inlineEditor;
    private String inlineId;
    private int savedPosition,savedOffset;
    private void colors(){
        boolean dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        BG=Color.parseColor(dark?"#10151c":"#f5f7fa"); PAPER=Color.parseColor(dark?"#1b2531":"#ffffff");
        INK=Color.parseColor(dark?"#e9eff6":"#202833"); MUTED=Color.parseColor(dark?"#a6b2c0":"#687585");
        LINE=Color.parseColor(dark?"#364453":"#e0e5ec"); NAVY=Color.parseColor(dark?"#91c4ff":"#2768aa");
        TINT=Color.parseColor(dark?"#233d59":"#eaf3fe"); DANGER=Color.parseColor(dark?"#fd9292":"#ae3b3b");
    }
    private GradientDrawable surface(int color,int stroke,int radius){GradientDrawable x=new GradientDrawable();x.setColor(color);x.setCornerRadius(dp(radius));if(stroke!=0)x.setStroke(dp(1),stroke);return x;}
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean syncing=new AtomicBoolean(false);
    private LocalDb db;
    private ApiClient api;
    private SyncEngine sync;
    private boolean quickRequested, archived, homeShowing, editorReadOnly;
    private String category="inbox", search="", lastSavedText="";
    private LocalDb.Note activeNote;
    private long sessionEditTime;
    private EditText noteInput;
    private Spinner categorySpinner;
    private TextView statusView;
    private ListView listView;
    private List<LocalDb.Note> list=new ArrayList<>();
    private BaseAdapter listAdapter;
    private Runnable saveJob;
    private boolean foreground;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!foreground) return;
            requestSync();
            ui.postDelayed(this,60000);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        colors();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if(Build.VERSION.SDK_INT>=35) getWindow().setNavigationBarContrastEnforced(false);
        db=new LocalDb(this);
        api=new ApiClient(this);
        sync=new SyncEngine(api,db);
        quickRequested=isQuickIntent(getIntent());
        if(api.hasSession()) openInitial(); else showLogin();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if(isQuickIntent(intent)) {
            finishEditing();homeShowing=false;
            quickRequested=true;
            if(api.hasSession()) showEditor(null);
            else showLogin();
        }
    }
    private static boolean isQuickIntent(Intent intent) {
        return intent.getBooleanExtra("quick",false)
                || "tw.idv.christorng.mynoteapp.QUICK_ADD".equals(intent.getAction());
    }
    @Override protected void onResume() {
        super.onResume();foreground=true;
        ui.removeCallbacks(poll);
        if(api.hasSession()) ui.post(poll);
    }
    @Override protected void onPause() {
        foreground=false;ui.removeCallbacks(poll);
        if(!editorReadOnly) saveEditor(true);
        super.onPause();
    }
    @Override protected void onDestroy() {
        ui.removeCallbacks(poll);
        if(saveJob!=null)ui.removeCallbacks(saveJob);
        io.shutdown();
        db.close();
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if(activeNote!=null) { closeEditor();return; }
        if(searchOpen&&homeShowing){searchOpen=false;search="";showHome();return;}
        super.onBackPressed();
    }

    private static final int TOUCH_TARGET = 48;

    private int dp(float value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v; }
    private LinearLayout row() { LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v; }
    private LinearLayout.LayoutParams fill() {return new LinearLayout.LayoutParams(-1,-1);}
    private LinearLayout.LayoutParams wrap() {return new LinearLayout.LayoutParams(-2,-2);}
    private LinearLayout.LayoutParams weight() {return new LinearLayout.LayoutParams(0,-2,1);}
    private LinearLayout.LayoutParams weightHeight() {return new LinearLayout.LayoutParams(-1,0,1);}
    private void pad(View v,int horizontal,int vertical) {v.setPadding(dp(horizontal),dp(vertical),dp(horizontal),dp(vertical));}
    private Button button(String text,Runnable onClick) {
        Button b=new Button(this);b.setText(text);b.setTextSize(12);
        b.setAllCaps(false);b.setMinHeight(dp(TOUCH_TARGET));b.setMinimumHeight(dp(TOUCH_TARGET));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(8),dp(3),dp(8),dp(3));b.setTextColor(INK);b.setBackground(surface(PAPER,LINE,8));
        if(onClick!=null)b.setOnClickListener(v->onClick.run());
        return b;
    }
    private TextView text(String value,int size,boolean bold) {
        TextView t=new TextView(this);t.setText(value);t.setTextColor(INK);t.setTextSize(size);
        if(bold)t.setTypeface(null,Typeface.BOLD);return t;
    }
    private LinearLayout root() {
        LinearLayout outer=column();outer.setBackgroundColor(BG);outer.setFitsSystemWindows(true);
        LinearLayout r=column();r.setBackgroundColor(BG);pad(r,8,4);
        outer.addView(r,fill());setContentView(outer);return r;
    }
    private Button compactButton(String label,Runnable action) {
        Button b=button(label,action);
        b.setMinHeight(0);b.setMinimumHeight(0);
        b.setPadding(dp(8),0,dp(8),0);
        b.setIncludeFontPadding(false);
        return b;
    }
    private void banner(LinearLayout r,String title,Button action) {
        LinearLayout line=row();
        TextView heading=text(title,20,true);heading.setTextColor(NAVY);
        line.addView(heading,weight());
        if(action!=null)line.addView(action,wrap());
        r.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }
    private ImageButton iconButton(int icon, String label, int color, Runnable action) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setColorFilter(color);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(TINT), null,
                surface(Color.WHITE, 0, 8)));
        button.setContentDescription(label);
        button.setTooltipText(label);
        if (action != null) button.setOnClickListener(v -> action.run());
        return button;
    }

    private void addIcon(LinearLayout row, int icon, String label, int color, Runnable action) {
        row.addView(iconButton(icon, label, color, action),
                new LinearLayout.LayoutParams(dp(CHROME_HEIGHT), dp(CHROME_HEIGHT)));
    }

    private void setArchiveIcon(ImageButton button, boolean archived) {
        String label = archived ? "Restore note" : "Archive note";
        button.setImageResource(archived ? R.drawable.ic_restore : R.drawable.ic_archive);
        button.setContentDescription(label);
        button.setTooltipText(label);
    }
    private void message(String s) {
        if(statusView!=null)statusView.setText(s);
    }
    private void toast(String s) {Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}

    private void openInitial() {
        if(quickRequested)showEditor(null);else showHome();
        requestSync();
    }
    private void showLogin() {
        homeShowing=false;activeNote=null;noteInput=null;inlineId=null;inlineEditor=false;
        LinearLayout r=root();
        banner(r,"My Note App",null);
        TextView help=text("登入既有 MyNote 帳號。筆記將繼續儲存在原本的 Cloudflare 後端。",14,false);
        pad(help,0,18);r.addView(help);
        TextView serverLabel=text("MyNote Worker HTTPS 網址",13,true);
        r.addView(serverLabel);
        EditText server=new EditText(this);server.setSingleLine(true);
        server.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        server.setHint("https://your-mynote-worker.workers.dev");
        server.setText(api.origin());
        r.addView(server,new LinearLayout.LayoutParams(-1,-2));
        TextView nameLabel=text("裝置名稱",13,true);r.addView(nameLabel);
        EditText name=new EditText(this);name.setSingleLine(true);
        name.setText(api.deviceName());r.addView(name,new LinearLayout.LayoutParams(-1,-2));
        TextView codeLabel=text("存取碼",13,true);pad(codeLabel,0,12);r.addView(codeLabel);
        EditText code=new EditText(this);code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        r.addView(code,new LinearLayout.LayoutParams(-1,-2));
        EditText recovery=new EditText(this);recovery.setSingleLine(true);recovery.setHint("Optional: restore old device ID");
        recovery.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        r.addView(recovery,new LinearLayout.LayoutParams(-1,-2));
        Button go=button("登入",()->{
            String access=code.getText().toString(), deviceName=name.getText().toString().trim();
            String recoveryId=recovery.getText().toString().trim();
            if(!recoveryId.isEmpty()&&!recoveryId.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {toast("Invalid device ID");return;}
            if(access.isEmpty()) {toast("請輸入存取碼");return;}
            try { api.setOrigin(server.getText().toString()); }
            catch(Exception e) {toast("伺服器網址無效："+e.getMessage());return;}
            io.execute(()->{
                try {
                    api.login(access,deviceName.isEmpty()?"Android":deviceName,recoveryId);
                    runOnUiThread(()->{code.setText("");openInitial();ui.removeCallbacks(poll);ui.post(poll);});
                }catch(Exception e) {runOnUiThread(()->toast("登入失敗："+e.getMessage()));}
            });
        });
        r.addView(go);
        statusView=text("登入工作階段會加密保存在 Android Keystore。",12,false);
        r.addView(statusView);
    }

    private void rememberScroll(){
        if(listView!=null){savedPosition=listView.getFirstVisiblePosition();View v=listView.getChildAt(0);savedOffset=v==null?0:v.getTop();}
    }
    private void closeEditor(){
        boolean wasInline=inlineEditor;
        if(noteInput!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(noteInput.getWindowToken(),0);
        finishEditing();quickRequested=false;
        showHome();
        if(wasInline&&listView!=null)listView.setSelectionFromTop(savedPosition,savedOffset);
    }
    private void showHome() {
        if(activeNote!=null)finishEditing();
        homeShowing=true;quickRequested=false;inlineEditor=false;inlineId=null;editorPanel=null;noteInput=null;
        LinearLayout r=root();homeRoot=r;
        homeChrome=column();
        LinearLayout header=row();
        TextView brand=text("MyNote",16,true);header.addView(brand,wrap());
        statusView=text("",10,false);homeStatusView=statusView;statusView.setTextColor(MUTED);statusView.setSingleLine(true);statusView.setEllipsize(TextUtils.TruncateAt.END);pad(statusView,6,0);header.addView(statusView,weight());
        Button app=compactButton("App",null);app.setBackground(surface(BG,0,6));app.setOnClickListener(v->showMenu(app));header.addView(app,new LinearLayout.LayoutParams(-2,dp(CHROME_HEIGHT)));
        deviceLabel=text(api.deviceName(),12,false);pad(deviceLabel,8,0);deviceLabel.setMinHeight(dp(CHROME_HEIGHT));deviceLabel.setGravity(Gravity.CENTER);deviceLabel.setTextColor(NAVY);deviceLabel.setOnClickListener(v->renameDevice());header.addView(deviceLabel,wrap());
        Button signOut=compactButton("Sign out",()->new AlertDialog.Builder(this).setMessage("Sign out? Unsynced notes stay on this device.").setNegativeButton("Cancel",null).setPositiveButton("Sign out",(a,b)->{api.clearSession();showLogin();}).show());signOut.setBackground(surface(BG,0,6));header.addView(signOut,new LinearLayout.LayoutParams(-2,dp(CHROME_HEIGHT)));
        homeChrome.addView(header,new LinearLayout.LayoutParams(-1,dp(CHROME_HEIGHT)));
        LinearLayout catHeader=row();TextView catLabel=text("CATEGORIES",11,true);catLabel.setTextColor(MUTED);catHeader.addView(catLabel,weight());
        addIcon(catHeader,R.drawable.ic_rename,"Rename category",INK,this::renameCategory);
        addIcon(catHeader,R.drawable.ic_delete,"Delete category",INK,this::deleteCategory);
        homeChrome.addView(catHeader,new LinearLayout.LayoutParams(-1,dp(CHROME_HEIGHT)));
        HorizontalScrollView strip=new HorizontalScrollView(this);strip.setHorizontalScrollBarEnabled(false);categoryNav=row();
        strip.addView(categoryNav);homeChrome.addView(strip,new LinearLayout.LayoutParams(-1,dp(CHROME_HEIGHT)));
        LinearLayout tabs=row();
        currentCount=text("",13,false);archiveCount=text("",13,false);
        for(TextView t:new TextView[]{currentCount,archiveCount}){pad(t,9,0);t.setGravity(Gravity.CENTER);tabs.addView(t,new LinearLayout.LayoutParams(-2,dp(CHROME_HEIGHT)));}
        currentCount.setOnClickListener(v->{archived=false;showHome();});
        archiveCount.setOnClickListener(v->{archived=true;showHome();});
        // A plain View measured with WRAP_CONTENT consumes the entire available height.
        // The spacer must expand horizontally only, never vertically.
        tabs.addView(new View(this),new LinearLayout.LayoutParams(0,0,1));
        final EditText filter=new EditText(this);filter.setSingleLine(true);filter.setTextSize(14);filter.setTextColor(INK);filter.setHintTextColor(MUTED);filter.setHint("Search text or date");filter.setBackground(surface(PAPER,LINE,8));pad(filter,9,4);
        filter.setText(search);filter.setSelection(filter.length());filter.setVisibility(searchOpen||!search.isEmpty()?View.VISIBLE:View.GONE);
        ImageButton searchButton = iconButton(R.drawable.ic_search, "Search", INK, null);
        updateSearchIcon(searchButton, filter.getVisibility() == View.VISIBLE);
        searchButton.setOnClickListener(v -> {
            searchOpen = filter.getVisibility() != View.VISIBLE;
            filter.setVisibility(searchOpen ? View.VISIBLE : View.GONE);
            updateSearchIcon(searchButton, searchOpen);
            InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (searchOpen) {
                filter.requestFocus();
                keyboard.showSoftInput(filter, InputMethodManager.SHOW_IMPLICIT);
            } else {
                filter.setText("");
                keyboard.hideSoftInputFromWindow(filter.getWindowToken(), 0);
            }
        });
        tabs.addView(searchButton, new LinearLayout.LayoutParams(dp(CHROME_HEIGHT), dp(CHROME_HEIGHT)));
        homeChrome.addView(tabs, new LinearLayout.LayoutParams(-1, dp(CHROME_HEIGHT)));
        homeChrome.addView(filter, new LinearLayout.LayoutParams(-1, dp(40)));

        newNoteButton = compactButton("New note", this::startNewNote);
        newNoteButton.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        newNoteButton.setTextColor(NAVY);
        newNoteButton.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_add, 0, 0, 0);
        newNoteButton.setCompoundDrawablePadding(dp(4));
        newNoteButton.setCompoundDrawableTintList(ColorStateList.valueOf(NAVY));
        LinearLayout composer=column();
        composer.addView(newNoteButton, new LinearLayout.LayoutParams(-1, dp(NEW_NOTE_HEIGHT)));
        newHost=column();composer.addView(newHost,new LinearLayout.LayoutParams(-1,-2));
        listView=new ListView(this);listView.setDivider(new android.graphics.drawable.ColorDrawable(BG));listView.setDividerHeight(dp(4));listView.setCacheColorHint(Color.TRANSPARENT);listView.setItemsCanFocus(true);
        // Both headers are ordinary scrolling rows, never fixed above the list.
        listView.addHeaderView(homeChrome,null,false);
        listView.addHeaderView(composer,null,false);
        listView.setHeaderDividersEnabled(false);
        listAdapter=new BaseAdapter() {
            @Override public int getCount(){return list.size();}
            @Override public Object getItem(int position){return list.get(position);}
            @Override public long getItemId(int position){return position;}
            @Override public int getViewTypeCount(){return 2;}
            @Override public int getItemViewType(int p){return inlineId!=null&&inlineId.equals(list.get(p).id)?1:0;}
            @Override public View getView(int position,View convertView,ViewGroup parent){
                LocalDb.Note n=list.get(position);
                if(getItemViewType(position)==1&&editorPanel!=null)return editorPanel;
                LinearLayout cell;
                TextView title, excerpt, device, dates;
                ImageView lock;
                ImageButton copy, archive, delete;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof View[]) {
                    cell = (LinearLayout) convertView;
                    View[] views = (View[]) cell.getTag();
                    title = (TextView) views[0]; excerpt = (TextView) views[1];
                    device = (TextView) views[2]; dates = (TextView) views[3];
                    lock = (ImageView) views[4]; copy = (ImageButton) views[5];
                    archive = (ImageButton) views[6]; delete = (ImageButton) views[7];
                } else {
                    cell = column();
                    cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
                    pad(cell, 8, 4);
                    cell.setBackground(surface(PAPER, LINE, 9));

                    LinearLayout titleRow = row();
                    title = text("", 14, true);
                    titleRow.addView(title, weight());
                    ImageView disclosure = new ImageView(MainActivity.this);
                    disclosure.setImageResource(R.drawable.ic_expand);
                    disclosure.setColorFilter(MUTED);
                    titleRow.addView(disclosure, new LinearLayout.LayoutParams(dp(20), dp(20)));
                    cell.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
                    excerpt = text("", 12, false);
                    excerpt.setTextColor(MUTED);
                    cell.addView(excerpt, new LinearLayout.LayoutParams(-1, -2));
                    for (TextView preview : new TextView[]{title, excerpt}) {
                        preview.setEllipsize(TextUtils.TruncateAt.END);
                        preview.setLinkTextColor(NAVY);
                    }

                    LinearLayout footer = row();
                    device = text("", 10, false);
                    device.setTextColor(NAVY);
                    device.setMaxWidth(dp(40));
                    device.setSingleLine(true);
                    device.setEllipsize(TextUtils.TruncateAt.END);
                    footer.addView(device, wrap());
                    dates = text("", 10, false);
                    dates.setTextColor(MUTED);
                    dates.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                    dates.setSingleLine(true);
                    dates.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams datesParams = weight();
                    datesParams.leftMargin = dp(4);
                    footer.addView(dates, datesParams);
                    lock = new ImageView(MainActivity.this);
                    lock.setImageResource(R.drawable.ic_lock);
                    lock.setColorFilter(MUTED);
                    lock.setContentDescription("Read only");
                    footer.addView(lock, new LinearLayout.LayoutParams(dp(16), dp(16)));

                    copy = iconButton(R.drawable.ic_copy, "Copy entire note", INK, null);
                    archive = iconButton(R.drawable.ic_archive, "Archive note", INK, null);
                    delete = iconButton(R.drawable.ic_delete, "Delete note", DANGER, null);
                    for (ImageButton action : new ImageButton[]{copy, archive, delete}) {
                        footer.addView(action, new LinearLayout.LayoutParams(dp(TOUCH_TARGET), dp(TOUCH_TARGET)));
                    }
                    cell.addView(footer);
                    cell.setTag(new View[]{title, excerpt, device, dates, lock, copy, archive, delete});
                }
                String[] parts=n.content.split("\\r?\\n",2);String extra=parts.length>1?parts[1].replaceAll("[\\r\\n]+"," ").trim():"";
                title.setMaxLines(extra.isEmpty()?2:1);title.setText(parts[0]);Linkify.addLinks(title,Linkify.WEB_URLS);title.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
                excerpt.setMaxLines(1);excerpt.setText(extra);excerpt.setVisibility(extra.isEmpty()?View.GONE:View.VISIBLE);Linkify.addLinks(excerpt,Linkify.WEB_URLS);excerpt.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
                for(TextView t:new TextView[]{title,excerpt}){t.setFocusable(false);t.setOnClickListener(v->showEditor(n));}
                boolean owned=n.originDeviceId.equals(api.deviceId());device.setText(n.originDeviceName);dates.setText(compactDates(n));lock.setVisibility(owned?View.GONE:View.VISIBLE);delete.setVisibility(View.VISIBLE);
                copy.setOnClickListener(v->copy(n.content));setArchiveIcon(archive,n.archivedAt!=null);
                archive.setOnClickListener(v->{if(activeNote!=null)finishEditing();db.archive(n.id,n.archivedAt==null);requestSync();refreshList();});
                delete.setOnClickListener(v->confirmDelete(n));cell.setOnClickListener(v->showEditor(n));
                return cell;
            }
        };
        listView.setBackgroundColor(BG);listView.setAdapter(listAdapter);listView.setOnItemClickListener((p,v,pos,id)->{int i=pos-HEADER_COUNT;if(i>=0&&i<list.size())showEditor(list.get(i));});listView.setOnItemLongClickListener((p,v,pos,id)->{int i=pos-HEADER_COUNT;if(i<0||i>=list.size())return false;noteActions(list.get(i));return true;});
        r.addView(listView,weightHeight());
        filter.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){search=s.toString();if(activeNote!=null){finishEditing();newHost.removeAllViews();}refreshList();}
            @Override public void afterTextChanged(Editable e){}
        });
        refreshList();
    }
    private void updateSearchIcon(ImageButton button, boolean open) {
        String label = open ? "Close search" : "Search";
        button.setImageResource(open ? R.drawable.ic_delete : R.drawable.ic_search);
        button.setContentDescription(label);
        button.setTooltipText(label);
    }

    private final class NoteScrollView extends ScrollView {
        private float lastY;
        NoteScrollView(Context context){super(context);setNestedScrollingEnabled(true);}
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
            int action=e.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN){lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(canScrollVertically(1)||canScrollVertically(-1));}
            else if(action==android.view.MotionEvent.ACTION_MOVE){float dy=lastY-e.getY();if(Math.abs(dy)>1){getParent().requestDisallowInterceptTouchEvent(canScrollVertically(dy>0?1:-1));lastY=e.getY();}}
            else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);}
            return super.dispatchTouchEvent(e);
        }
    }

    private final class NoteEditText extends EditText {
        private float lastY;
        NoteEditText(Context context){super(context);setVerticalScrollBarEnabled(true);}
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
            int action=e.getActionMasked();
            float dy=lastY-e.getY();
            if(action==android.view.MotionEvent.ACTION_DOWN)lastY=e.getY();
            boolean handled=super.dispatchTouchEvent(e);
            if(getParent()==null)return handled;
            if(action==android.view.MotionEvent.ACTION_MOVE&&Math.abs(dy)>1){
                getParent().requestDisallowInterceptTouchEvent(canScrollVertically(dy>0?1:-1));lastY=e.getY();
            }else if(action==android.view.MotionEvent.ACTION_DOWN){
                getParent().requestDisallowInterceptTouchEvent(canScrollVertically(1)||canScrollVertically(-1));
            }else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL){
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return handled;
        }
    }

    private void startNewNote() {
        if (activeNote != null) finishEditing();
        if (archived) {
            archived = false;
            refreshList();
            listView.setSelection(0);
        }
        showEditor(null);
    }

    private void refreshList() {
        if(listAdapter==null||!homeShowing||activeNote!=null)return;
        list=db.list(archived,category,search);
        listAdapter.notifyDataSetChanged();
        int[] totals=db.counts(category,search);currentCount.setText("Current "+totals[0]);archiveCount.setText("Archive "+totals[1]);
        currentCount.setBackground(surface(archived?BG:TINT,archived?0:LINE,8));currentCount.setTextColor(archived?INK:NAVY);
        archiveCount.setBackground(surface(archived?TINT:BG,archived?LINE:0,8));archiveCount.setTextColor(archived?NAVY:INK);
        int x=((HorizontalScrollView)categoryNav.getParent()).getScrollX();categoryNav.removeAllViews();
        for(LocalDb.Category c:db.categories()){
            Button chip=compactButton(c.name+"  "+db.currentCount(c.id),()->{category=c.id;showHome();});boolean selected=category.equals(c.id);chip.setBackground(surface(selected?TINT:PAPER,selected?NAVY:LINE,8));chip.setTextColor(selected?NAVY:INK);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(CHROME_HEIGHT));p.rightMargin=dp(5);categoryNav.addView(chip,p);
        }
        addIcon(categoryNav,R.drawable.ic_add,"Add category",INK,this::addCategory);
        categoryNav.post(()->((HorizontalScrollView)categoryNav.getParent()).scrollTo(x,0));
        message("Synced / Local");
    }
    private static boolean sameMinute(long a,long b){return a/60000==b/60000;}
    private static String datePart(long epoch,boolean date){
        Date v=new Date(epoch);String day=new SimpleDateFormat("yyyy",Locale.US).format(v);String year=new SimpleDateFormat("yyyy",Locale.US).format(new Date());
        java.util.Calendar cal=java.util.Calendar.getInstance();cal.setTime(v);
        String stamp=new SimpleDateFormat(day.equals(year)?"M/d":"yyyy/M/d",Locale.US).format(v)+" "+(cal.get(java.util.Calendar.DAY_OF_WEEK)-1)+" ";
        return (date?stamp:"")+new SimpleDateFormat("H:mm",Locale.US).format(v);
    }
    private static boolean sameDay(long a,long b){return new SimpleDateFormat("yyyyMMdd",Locale.US).format(new Date(a)).equals(new SimpleDateFormat("yyyyMMdd",Locale.US).format(new Date(b)));}
    private static String compactDates(LocalDb.Note n){return sameMinute(n.createdAt,n.updatedAt)?datePart(n.createdAt,true)+" Created":datePart(n.createdAt,true)+" C "+datePart(n.updatedAt,!sameDay(n.createdAt,n.updatedAt))+" E";}
    private static String timestamp(long epoch){return datePart(epoch,true);}

    private void showEditor(LocalDb.Note existing) {
        if(activeNote!=null)finishEditing();
        inlineEditor=homeShowing&&!quickRequested;
        if(inlineEditor){rememberScroll();newHost.removeAllViews();}
        homeShowing=inlineEditor;
        sessionEditTime=System.currentTimeMillis();
        if(existing==null) {
            LocalDb.Note n=new LocalDb.Note();
            n.id=UUID.randomUUID().toString();n.categoryId=category;n.content="";
            n.originDeviceId=api.deviceId();n.originDeviceName=api.deviceName();
            n.createdAt=sessionEditTime;n.updatedAt=sessionEditTime;n.revision=0;
            activeNote=n;
        }else activeNote=existing;
        editorReadOnly=!activeNote.originDeviceId.equals(api.deviceId());
        lastSavedText=activeNote.content;
        LinearLayout r=inlineEditor?column():root();
        if(inlineEditor){pad(r,8,7);r.setBackground(surface(PAPER,NAVY,9));editorPanel=r;if(existing!=null)r.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,-2));}
        LinearLayout heading=row();
        TextView title=text(existing==null?"New note":compactDates(activeNote),11,false);
        title.setGravity(Gravity.CENTER_VERTICAL);title.setTextColor(NAVY);heading.addView(title,weight());
        if (existing != null) {
            addIcon(heading, R.drawable.ic_copy, "Copy entire note", NAVY,
                    () -> copy(noteInput != null ? noteInput.getText().toString() : activeNote.content));
        }
        r.addView(heading);
        List<LocalDb.Category> cats=db.categories();
        if(existing != null && !editorReadOnly) {
            categorySpinner=new Spinner(this);
            ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item);
            int selected=0;
            for(int i=0;i<cats.size();i++) {
                adapter.add(cats.get(i).name);
                if(cats.get(i).id.equals(activeNote.categoryId))selected=i;
            }
            categorySpinner.setAdapter(adapter);categorySpinner.setSelection(selected);
            categorySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                @Override public void onItemSelected(AdapterView<?> p,View view,int position,long id){scheduleSave();}
                @Override public void onNothingSelected(AdapterView<?> p){}
            });
            r.addView(categorySpinner,new LinearLayout.LayoutParams(-1,-2));
        } else if (editorReadOnly) {
            TextView readOnlyLabel=text("Read only · "+activeNote.originDeviceName,11,false);
            pad(readOnlyLabel,1,12);r.addView(readOnlyLabel);
        }
        if(editorReadOnly) {
            ScrollView sc=new NoteScrollView(this);
            TextView read=text(activeNote.content,17,false);
            read.setAutoLinkMask(Linkify.WEB_URLS);read.setLinksClickable(true);read.setTextIsSelectable(true);read.setLinkTextColor(NAVY);
            pad(read,7,12);sc.addView(read);r.addView(sc,inlineEditor?new LinearLayout.LayoutParams(-1,dp(180)):weightHeight());
        } else {
            noteInput=new NoteEditText(this);
            noteInput.setGravity(Gravity.TOP|Gravity.START);
            noteInput.setTextSize(16);noteInput.setTextColor(INK);noteInput.setHintTextColor(MUTED);noteInput.setBackgroundColor(PAPER);pad(noteInput,3,8);
            noteInput.setHint("Type here…");
            noteInput.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            noteInput.setText(activeNote.content);noteInput.setSelection(noteInput.length());
            // An inline editor is a scrollable list row, so it must have a finite
            // height. The outer list remains free to move above and below it.
            r.addView(noteInput,inlineEditor?new LinearLayout.LayoutParams(-1,dp(220)):weightHeight());
            noteInput.addTextChangedListener(new TextWatcher(){
                @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                @Override public void onTextChanged(CharSequence s,int start,int before,int count){scheduleSave();}
                @Override public void afterTextChanged(Editable e){}
            });

        }
        LinearLayout bottom=row();
        TextView editorStatus=text("Saved locally",10,false);editorStatus.setTextColor(MUTED);bottom.addView(editorStatus,weight());
        if(existing!=null) {
            addIcon(bottom,existing.archivedAt==null?R.drawable.ic_archive:R.drawable.ic_restore,
                    existing.archivedAt==null?"Archive note":"Restore note",INK,()->{
                saveEditor(false);
                db.archive(activeNote.id,activeNote.archivedAt==null);
                requestSync();closeEditor();
            });
            addIcon(bottom,R.drawable.ic_delete,"Delete note",DANGER,()->confirmDelete(activeNote));
        }
        Button close=compactButton("Close",this::closeEditor);close.setTextColor(NAVY);close.setBackground(surface(TINT,NAVY,8));
        if (existing != null) {
            close.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_collapse, 0, 0, 0);
            close.setCompoundDrawablePadding(dp(4));
            close.setCompoundDrawableTintList(ColorStateList.valueOf(NAVY));
        }
        bottom.addView(close,new LinearLayout.LayoutParams(-2,dp(CHROME_HEIGHT)));
        r.addView(bottom,new LinearLayout.LayoutParams(-1,dp(CHROME_HEIGHT)));
        statusView=editorStatus;
        if(inlineEditor){
            if(existing==null){
                inlineId=null;
                newNoteButton.setVisibility(View.GONE);
                newHost.addView(r,new LinearLayout.LayoutParams(-1,-2));
                listView.setSelectionFromTop(1,0);
            }else {
                inlineId=existing.id;
                listAdapter.notifyDataSetChanged();
                for(int i=0;i<list.size();i++)if(list.get(i).id.equals(existing.id)){listView.setSelectionFromTop(i+HEADER_COUNT,0);break;}
            }
        }
        if(!editorReadOnly&&noteInput!=null){
            final EditText input=noteInput;
            input.post(()->{
                if(noteInput!=input)return;
                input.requestFocus();
                input.postDelayed(()->{if(noteInput==input&&input.hasFocus())((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);},140);
            });
        }
    }

    private void scheduleSave() {
        if(saveJob!=null)ui.removeCallbacks(saveJob);
        saveJob=()->saveEditor(false);
        ui.postDelayed(saveJob,550);
    }
    private void saveEditor(boolean closing) {
        if(activeNote==null || editorReadOnly || noteInput==null)return;
        if(saveJob!=null){ui.removeCallbacks(saveJob);saveJob=null;}
        String content=noteInput.getText().toString();
        String selectedCategory=activeNote.categoryId;
        if(categorySpinner!=null) {
            List<LocalDb.Category> cats=db.categories();
            int i=categorySpinner.getSelectedItemPosition();
            if(i>=0&&i<cats.size())selectedCategory=cats.get(i).id;
        }
        if(content.equals(lastSavedText) && selectedCategory.equals(activeNote.categoryId))return;
        if(content.trim().isEmpty()) {
            if(closing && activeNote.revision>0){db.remove(activeNote.id);requestSync();}
            return;
        }
        activeNote.categoryId=selectedCategory;
        activeNote.content=content;
        activeNote.revision=Math.max(0,activeNote.revision)+1;
        activeNote.updatedAt=(activeNote.revision==1||sessionEditTime==activeNote.createdAt)?activeNote.createdAt:sessionEditTime;
        db.save(activeNote);
        lastSavedText=content;
        message("已儲存本機 · 待同步");
        requestSync();
    }
    private void finishEditing() {
        saveEditor(true);
        activeNote=null;noteInput=null;categorySpinner=null;
        editorReadOnly=false;inlineId=null;editorPanel=null;
        if(homeShowing&&homeStatusView!=null)statusView=homeStatusView;
        if(newHost!=null){newHost.removeAllViews();newHost.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));}
        if(newNoteButton!=null)newNoteButton.setVisibility(View.VISIBLE);
    }
    private void noteActions(LocalDb.Note note) {
        boolean owned=note.originDeviceId.equals(api.deviceId());
        String[] actions=owned
                ?new String[]{"複製全部","開啟筆記",note.archivedAt==null?"封存":"還原","刪除"}
                :new String[]{"複製全部","開啟筆記",note.archivedAt==null?"封存":"還原","刪除"};
        new AlertDialog.Builder(this).setTitle("筆記操作").setItems(actions,(dialog,which)->{
            if(which==0)copy(note.content);
            if(which==1)showEditor(note);
            if(which==2) {db.archive(note.id,note.archivedAt==null);requestSync();refreshList();}
            if(which==3)confirmDelete(note);
        }).show();
    }
    private void confirmDelete(LocalDb.Note note) {
        
        new AlertDialog.Builder(this).setTitle("刪除筆記？")
                .setMessage("刪除將同步至所有裝置，無法復原。")
                .setNegativeButton("取消",null)
                .setPositiveButton("刪除",(dialog,which)->{
                    finishEditing();db.remove(note.id);requestSync();showHome();
                }).show();
    }
    private void copy(String contents) {
        ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("MyNote",contents));toast("已複製");
    }
    private void showMenu(View anchor) {
        PopupMenu popup=new PopupMenu(this,anchor);
        Menu menu=popup.getMenu();
        menu.add("新增分類");menu.add("重新命名目前分類");menu.add("刪除目前分類");
        menu.add("重新整理 / 同步");menu.add("建立桌面新增捷徑");menu.add("更改裝置名稱");menu.add("重新登入");
        popup.setOnMenuItemClickListener(item->{
            String label=item.getTitle().toString();
            if(label.equals("新增分類"))addCategory();
            else if(label.startsWith("重新命名"))renameCategory();
            else if(label.startsWith("刪除目前"))deleteCategory();
            else if(label.startsWith("重新整理"))requestSync();
            else if(label.startsWith("建立桌面"))pinShortcut();
            else if(label.startsWith("更改裝置"))renameDevice();
            else if(label.equals("重新登入")){
                // Preserve offline notes and device identity; revoke only the current session.
                api.clearSession();showLogin();
            }
            return true;
        });
        popup.show();
    }
    private interface TextAction {void run(String text) throws Exception;}
    private void ask(String title,String initial,TextAction action) {
        EditText value=new EditText(this);value.setSingleLine(true);
        value.setText(initial);value.setSelection(value.length());
        new AlertDialog.Builder(this).setTitle(title).setView(value)
                .setNegativeButton("取消",null)
                .setPositiveButton("確定",(dialog,which)->{
                    String s=value.getText().toString().trim();if(s.isEmpty())return;
                    try {action.run(s);}catch(Exception e){toast(e.getMessage());}
                }).show();
    }
    private void doCategory(String method,JSONObject body) {
        io.execute(()->{
            try {
                api.request("/category",method,body);
                sync.run();
                runOnUiThread(this::showHome);
            }catch(Exception e){runOnUiThread(()->toast("分類異動失敗："+e.getMessage()));}
        });
    }
    private void addCategory(){ask("新增分類","",name->{
        doCategory("POST",new JSONObject().put("id",UUID.randomUUID().toString()).put("name",name));
    });}
    private void renameCategory(){
        LocalDb.Category current=null;
        for(LocalDb.Category c:db.categories())if(c.id.equals(category))current=c;
        if(current==null)return;
        String id=current.id;
        ask("重新命名分類",current.name,name->doCategory("PATCH",new JSONObject().put("id",id).put("name",name)));
    }
    private void deleteCategory(){
        if("inbox".equals(category)){toast("Inbox 不可刪除");return;}
        String id=category;
        new AlertDialog.Builder(this).setTitle("刪除分類？")
                .setMessage("分類內筆記會移回 Inbox。")
                .setNegativeButton("取消",null)
                .setPositiveButton("刪除",(dialog,which)->{
                    category="inbox";
                    try{doCategory("DELETE",new JSONObject().put("id",id));}
                    catch(Exception e){toast(e.getMessage());}
                }).show();
    }
    private void renameDevice() {
        ask("裝置名稱",api.deviceName(),name->{
            io.execute(()->{
                try {
                    api.request("/device","PATCH",new JSONObject().put("name",name));
                    api.changeName(name);requestSync();runOnUiThread(this::showHome);
                }catch(Exception e){runOnUiThread(()->toast("更名失敗："+e.getMessage()));}
            });
        });
    }
    private void pinShortcut() {
        if(Build.VERSION.SDK_INT<26){toast("需要 Android 8 以上");return;}
        ShortcutManager manager=getSystemService(ShortcutManager.class);
        if(manager==null || !manager.isRequestPinShortcutSupported()) {
            toast("請長按 App 圖示，拖曳「新增筆記」到桌面");return;
        }
        Intent launch=new Intent(this,MainActivity.class).setAction("tw.idv.christorng.mynoteapp.QUICK_ADD")
                .putExtra("quick",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        ShortcutInfo shortcut=new ShortcutInfo.Builder(this,"pinned_new_note")
                .setShortLabel("新增筆記").setLongLabel("My Note App：立即新增筆記")
                .setIcon(Icon.createWithResource(this,R.drawable.ic_quick))
                .setIntent(launch).build();
        manager.requestPinShortcut(shortcut,null);
    }

    private void requestSync() {
        if(!api.hasSession()||!syncing.compareAndSet(false,true))return;
        io.execute(()->{
            String error=null;
            try {sync.run();}
            catch(ApiClient.ApiException e){
                if(e.code==401)error="登入過期，請重新登入；本機筆記已保留";
                else error="同步失敗（"+e.code+"）："+e.getMessage();
            }catch(Exception e){error="離線或同步失敗，已保留本機資料";}
            finally {syncing.set(false);}
            String result=error;
            runOnUiThread(()->{
                if(homeShowing&&activeNote==null)refreshList();
                if(result!=null)message(result);
                else message("Synced");
            });
        });
    }
}
