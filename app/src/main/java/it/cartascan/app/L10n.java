package it.cartascan.app;

import android.content.Context;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/** UI-only language preference. OCR language and stored documents are not changed. */
final class L10n {
    private static volatile Map<String,String> catalogue;
    private static final String[] ASSETS={"l10n_main_en.json","l10n_editor_en.json","l10n_system_en.json"};
    private L10n(){}
    static boolean isEnglish(Context context){
        return context.getSharedPreferences("cartascan_ui",Context.MODE_PRIVATE).getBoolean("english",false);
    }
    static void setEnglish(Context context,boolean value){
        context.getSharedPreferences("cartascan_ui",Context.MODE_PRIVATE).edit().putBoolean("english",value).apply();
    }
    static Locale locale(Context context){return isEnglish(context)?Locale.ENGLISH:Locale.ITALIAN;}
    static String t(Context context,String italian){
        if(italian==null||!isEnglish(context))return italian;
        Map<String,String> table=catalogue;
        if(table==null){
            synchronized(L10n.class){
                if(catalogue==null)catalogue=read(context.getApplicationContext());
                table=catalogue;
            }
        }
        String translated=table.get(italian);
        return translated==null?italian:translated;
    }
    static String f(Context context,String italian,Object... values){
        return String.format(locale(context),t(context,italian),values);
    }
    private static Map<String,String> read(Context context){
        HashMap<String,String> terms=new HashMap<>();
        for(String filename:ASSETS){
            try(InputStream input=context.getAssets().open(filename);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=input.read(buffer))!=-1)bytes.write(buffer,0,n);
                JSONObject object=new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                Iterator<String> keys=object.keys();
                while(keys.hasNext()){
                    String key=keys.next(),value=object.optString(key,"");
                    if(!value.isEmpty()&&!terms.containsKey(key))terms.put(key,value);
                }
            }catch(Exception e){android.util.Log.w("CartaScan","UI catalogue unavailable: "+filename);}
        }
        return Collections.unmodifiableMap(terms);
    }
}
