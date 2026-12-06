package org.shiva.video;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/** SHIVA's private catalog of completed / explicitly imported media. Files remain in their chosen folder. */
public final class GalleryActivity extends Activity {
    private static final int PICK=764;
    private static final int BG=0xff0d1421,PANEL=0xff1a2636,BLUE=0xff2563eb,LIGHT=0xffe6eefb,MUTED=0xffa5b6cb;
    private FrameLayout root;
    private LinearLayout layout,tools;
    private TextView status;
    private GridView grid;
    private Spinner sorting,filter;
    private MediaLibrary library;
    private List<MediaLibrary.Entry> all=new ArrayList<>(),shown=new ArrayList<>();
    private final Set<String> selected=new LinkedHashSet<>();
    private boolean selecting,loading,locked=true,authenticating,closed;
    private View cover;
    private String category="";
    private ExecutorService scanner=Executors.newSingleThreadExecutor();
    private ThreadPoolExecutor thumbs=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(80),new ThreadPoolExecutor.DiscardPolicy());
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(16*1024*1024){@Override protected int sizeOf(String key,Bitmap value){return value.getByteCount();}};
    private BaseAdapter adapter;
    private int dp(float x){return UiIcons.dp(this,x);}
    private TextView label(String t,int size,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    private Button btn(String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(LIGHT);b.setTextSize(12);b.setBackground(UiIcons.background(this,BLUE,10));b.setMinWidth(0);b.setPadding(dp(6),0,dp(6),0);return b;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);library=new MediaLibrary(this);
        root=new FrameLayout(this);layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(dp(8),dp(8),dp(8),dp(8));layout.setBackgroundColor(ThemePrefs.color(this,BG));root.addView(layout,new FrameLayout.LayoutParams(-1,-1));setContentView(root);root.setOnApplyWindowInsetsListener((v,insets)->{if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets b=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);}return insets;});root.requestApplyInsets();
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);layout.addView(bar,new LinearLayout.LayoutParams(-1,dp(48)));
        ImageButton back=UiIcons.button(this,R.drawable.ic_back,"Înapoi",PANEL);bar.addView(back,new LinearLayout.LayoutParams(dp(42),dp(42)));back.setOnClickListener(v->finish());
        TextView title=label("  Galerie",20,LIGHT);title.setTypeface(null,Typeface.BOLD);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button add=btn("Import");bar.addView(add,new LinearLayout.LayoutParams(dp(72),dp(42)));add.setOnClickListener(v->importFiles());
        Button choose=btn("Selectează");bar.addView(choose,new LinearLayout.LayoutParams(dp(96),dp(42)));choose.setOnClickListener(v->{selecting=!selecting;selected.clear();applyFilter();});
        LinearLayout filters=new LinearLayout(this);layout.addView(filters,new LinearLayout.LayoutParams(-1,dp(42)));
        filter=new Spinner(this);setOptions(filter,new String[]{"Toate","Video","Imagini","Audio","Favorite"});filters.addView(filter,new LinearLayout.LayoutParams(0,-1,1));
        sorting=new Spinner(this);setOptions(sorting,new String[]{"Cele mai noi","Durată","Rezoluție","Dimensiune","Nume"});filters.addView(sorting,new LinearLayout.LayoutParams(0,-1,1));
        Button cats=btn("Foldere");filters.addView(cats,new LinearLayout.LayoutParams(dp(78),-1));cats.setOnClickListener(v->categories());
        status=label("Se încarcă…",12,MUTED);layout.addView(status);
        tools=new LinearLayout(this);layout.addView(tools,new LinearLayout.LayoutParams(-1,dp(44)));
        grid=new GridView(this);grid.setNumColumns(getResources().getConfiguration().screenWidthDp>=600?3:2);grid.setHorizontalSpacing(dp(7));grid.setVerticalSpacing(dp(7));grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);layout.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        adapter=new BaseAdapter(){
            @Override public int getCount(){return shown.size();}
            @Override public Object getItem(int i){return shown.get(i);}
            @Override public long getItemId(int i){return i;}
            @Override public View getView(int i,View recycled,ViewGroup parent){
                MediaLibrary.Entry e=shown.get(i);LinearLayout card=new LinearLayout(GalleryActivity.this);card.setOrientation(1);card.setPadding(dp(5),dp(5),dp(5),dp(5));
                card.setBackground(UiIcons.background(GalleryActivity.this,selected.contains(e.uri)?BLUE:PANEL,10));
                FrameLayout preview=new FrameLayout(GalleryActivity.this);card.addView(preview,new LinearLayout.LayoutParams(-1,dp(122)));
                ImageView img=new ImageView(GalleryActivity.this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);preview.addView(img,new FrameLayout.LayoutParams(-1,-1));img.setTag(e.uri);
                TextView fallback=label(e.video()?"▶":e.audio()?"♫":"▧",36,MUTED);fallback.setGravity(Gravity.CENTER);preview.addView(fallback,new FrameLayout.LayoutParams(-1,-1));
                Bitmap cached=images.get(e.uri);if(cached!=null){img.setImageBitmap(cached);fallback.setVisibility(View.GONE);}
                else if(!e.audio())thumbs.execute(()->{
                    Bitmap b=images.get(e.uri);if(b==null)b=MediaInfo.thumbnail(GalleryActivity.this,e);if(b==null)return;images.put(e.uri,b);Bitmap result=b;
                    runOnUiThread(()->{if(!closed&&e.uri.equals(img.getTag())){img.setImageBitmap(result);fallback.setVisibility(View.GONE);}});
                });
                TextView title=label((selected.contains(e.uri)?"✓ ":"")+(e.favorite?"★ ":"")+e.name,13,LIGHT);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(title);
                TextView details=label((e.duration>0?MediaInfo.duration(e.duration)+" · ":"")+(e.height>0?e.width+"×"+e.height+" · ":"")+MediaInfo.size(e.size),11,MUTED);details.setSingleLine(true);card.addView(details);
                if(!e.category.isEmpty()){TextView cat=label(e.category,11,MUTED);cat.setSingleLine(true);card.addView(cat);}
                return card;
            }
        };
        grid.setAdapter(adapter);
        android.widget.AdapterView.OnItemSelectedListener changed=new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> x){}public void onItemSelected(android.widget.AdapterView<?> x,View v,int i,long id){applyFilter();}};
        filter.setOnItemSelectedListener(changed);sorting.setOnItemSelectedListener(changed);
        grid.setOnItemClickListener((p,v,i,id)->{MediaLibrary.Entry e=shown.get(i);if(selecting)toggle(e);else LocalPlayerActivity.open(this,Uri.parse(e.uri),e.name,e.mime);});
        grid.setOnItemLongClickListener((p,v,i,id)->{selecting=true;toggle(shown.get(i));return true;});
    }
    private void setOptions(Spinner s,String[] values){ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);}
    private void refresh(){
        if(loading||closed)return;loading=true;status.setText("Se citesc fișierele…");
        scanner.execute(()->{
            library.importPrevious();List<MediaLibrary.Entry> result=library.list();
            result.removeIf(e->!library.accessible(e.uri));
            for(MediaLibrary.Entry e:result){if(Thread.currentThread().isInterrupted())return;MediaInfo.inspect(this,e);}
            runOnUiThread(()->{if(closed)return;loading=false;all=result;applyFilter();});
        });
    }
    private void applyFilter(){
        if(adapter==null||filter.getSelectedItemPosition()<0)return;
        int kind=filter.getSelectedItemPosition(),sort=sorting.getSelectedItemPosition();
        shown=new ArrayList<>();
        for(MediaLibrary.Entry e:all)if((category.isEmpty()||e.category.equals(category))&&
            (kind==0||kind==1&&e.video()||kind==2&&e.image()||kind==3&&e.audio()||kind==4&&e.favorite))shown.add(e);
        Comparator<MediaLibrary.Entry> order=sort==1?Comparator.comparingLong(e->-e.duration):sort==2?Comparator.comparingLong(e->-(long)e.width*e.height):sort==3?Comparator.comparingLong(e->-e.size):sort==4?Comparator.comparing(e->e.name.toLowerCase(Locale.ROOT)):Comparator.comparingLong(e->-e.date);
        shown.sort(order);adapter.notifyDataSetChanged();
        status.setText(shown.size()+" fișiere"+(category.isEmpty()?"":" • "+category)+(selecting?" • "+selected.size()+" selectate":""));
        tools.removeAllViews();tools.setVisibility(selecting?View.VISIBLE:View.GONE);
        if(selecting){
            action("Toate",()->{for(MediaLibrary.Entry e:shown)selected.add(e.uri);applyFilter();});
            action("★",()->{library.update(selected,true,null);refresh();});
            action("Categorie",()->assignCategory());
            action("Distribuie",()->shareSelection());
        }
    }
    private void action(String name,Runnable r){Button b=btn(name);tools.addView(b,new LinearLayout.LayoutParams(0,-1,1));b.setOnClickListener(v->r.run());}
    private void toggle(MediaLibrary.Entry e){if(!selected.remove(e.uri))selected.add(e.uri);applyFilter();}
    private void assignCategory(){
        if(selected.isEmpty())return;EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Nume categorie (gol = fără categorie)");
        new AlertDialog.Builder(this).setTitle("Mută în categorie virtuală").setView(name).setPositiveButton("Salvează",(d,w)->{
            String text=name.getText().toString().trim();if(text.length()>40)text=text.substring(0,40);library.update(selected,null,text);selected.clear();selecting=false;refresh();
        }).setNegativeButton("Renunță",null).show();
    }
    private void categories(){
        List<String> names=new ArrayList<>();names.add("Toate folderele");
        for(MediaLibrary.Entry e:all)if(!e.category.isEmpty()&&!names.contains(e.category))names.add(e.category);
        new AlertDialog.Builder(this).setTitle("Foldere virtuale").setItems(names.toArray(new String[0]),(d,i)->{category=i==0?"":names.get(i);applyFilter();}).show();
    }
    private void shareSelection(){
        ArrayList<Uri> uris=new ArrayList<>();for(String u:selected)uris.add(Uri.parse(u));if(uris.isEmpty())return;
        try{Intent intent=new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent,"Distribuie fișiere"));}catch(Exception e){toast("Distribuirea nu este disponibilă.");}
    }
    private void importFiles(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","image/*","audio/*"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=PICK||result!=RESULT_OK||data==null)return;
        List<Uri> uris=new ArrayList<>();if(data.getData()!=null)uris.add(data.getData());if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)uris.add(data.getClipData().getItemAt(i).getUri());
        scanner.execute(()->{for(Uri u:uris)try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);library.importDocument(u);}catch(Exception ignored){}
            runOnUiThread(()->refresh());});
    }
    private boolean protectedGallery(){return AppLock.enabled(this,"app")||AppLock.enabled(this,"gallery");}
    private void lock(){
        if(cover!=null||root==null)return;getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER);l.setBackgroundColor(ThemePrefs.color(this,BG));l.setClickable(true);
        TextView t=label("Galerie blocată",20,LIGHT);l.addView(t);
        Button b=btn("Deblochează");l.addView(b,new LinearLayout.LayoutParams(dp(160),dp(48)));b.setOnClickListener(v->unlock());
        cover=l;root.addView(l,new FrameLayout.LayoutParams(-1,-1));
    }
    private void unlock(){
        if(authenticating)return;lock();authenticating=true;
        AppLock.authenticate(this,"Deblochează galeria",()->{authenticating=false;locked=false;if(cover!=null){root.removeView(cover);cover=null;}refresh();},()->authenticating=false);
    }
    @Override protected void onResume(){super.onResume();if(protectedGallery()){if(!authenticating&&locked)unlock();}else{locked=false;refresh();}}
    @Override protected void onPause(){if(protectedGallery()&&!authenticating){locked=true;lock();}super.onPause();}
    @Override protected void onDestroy(){closed=true;scanner.shutdownNow();thumbs.shutdownNow();images.evictAll();super.onDestroy();}
    @Override public void onBackPressed(){if(selecting&&!locked){selecting=false;selected.clear();applyFilter();}else super.onBackPressed();}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
