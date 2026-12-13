package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Optional screen gate, not encryption at rest. The archive is not rendered until
 * Android authenticates. UI owners must dismiss their own document-bearing dialogs
 * before onStop(), and gate all asynchronous callbacks that open document UI.
 */
final class ArchiveGate {
    private static final int CREDENTIAL_REQUEST=6311;
    private static final String ENABLED="device_gate_enabled";
    private enum Action { UNLOCK, ENABLE, DISABLE }

    private final Activity host;
    private final Runnable changed;
    private final SharedPreferences preferences;
    private final KeyguardManager keyguard;
    private boolean enabled, started, unlocked, closed;
    private boolean awaitingCredential;
    private Action request, resultWhenStarted;
    private AlertDialog settings;
    private CancellationSignal signal;
    private int revision;
    private String detail;

    ArchiveGate(Activity host,Runnable changed) {
        this.host=host;
        this.changed=changed;
        this.preferences=host.getSharedPreferences("cartascan_gate",Context.MODE_PRIVATE);
        enabled=preferences.getBoolean(ENABLED,false);
        keyguard=host.getSystemService(KeyguardManager.class);
        // Keep task switcher and screen captures from retaining an archive preview
        // even when a user enables the lock after their first exhibition of content.
        host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    boolean isEnabled(){return enabled;}
    private boolean deviceSecure(){
        try{return keyguard!=null&&keyguard.isDeviceSecure();}
        catch(RuntimeException ignored){return false;}
    }
    boolean mayShowArchive(){
        return !closed&&(!enabled||(started&&unlocked&&deviceSecure()));
    }
    void onStart(){
        started=true;
        Action delayed=resultWhenStarted;
        resultWhenStarted=null;
        if(delayed!=null)complete(delayed);
        else if(enabled)refresh();
    }
    void onStop(){
        started=false;
        dismissSettings();
        unlocked=false;
        detail=null;
        // API 28/29 opens the OS credential Activity, so preserve only this
        // one live token until Android returns a result to this exact instance.
        if(!awaitingCredential)cancelRequest();
        if(enabled)refresh();
    }
    void close(){
        closed=true;
        dismissSettings();
        unlocked=false;
        resultWhenStarted=null;
        cancelRequest();
    }
    private void refresh(){
        if(!closed&&!host.isFinishing()&&!host.isDestroyed())changed.run();
    }
    private void dismissSettings(){
        if(settings!=null){settings.dismiss();settings=null;}
    }
    private void cancelRequest(){
        revision++;
        request=null;
        awaitingCredential=false;
        if(signal!=null){signal.cancel();signal=null;}
    }

    private String tr(String italian){return L10n.t(host,italian);}

    View lockScreen(){
        LinearLayout block=new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        int p=dp(12);
        block.setPadding(p,p,p,p);
        TextView title=new TextView(host);
        title.setText(tr("Archivio bloccato"));
        title.setTextSize(24);title.setGravity(Gravity.START);
        title.setTextColor(0xff232831);
        block.addView(title);
        TextView message=new TextView(host);
        String guidance;
        if(!deviceSecure())guidance="Configura di nuovo un PIN, una sequenza o una password di blocco nelle Impostazioni di Android per accedere. Il blocco di CartaScan resta attivo.";
        else if(request!=null)guidance="Completa la verifica di Android.";
        else guidance=detail!=null?detail:"Verifica la tua identità con il blocco schermo di Android.";
        message.setText(tr(guidance));
        message.setPadding(0,p,0,p);message.setTextSize(16);message.setTextColor(0xff515b68);
        block.addView(message);
        Button button=new Button(host);
        button.setAllCaps(false);button.setMinHeight(dp(48));
        button.setFilterTouchesWhenObscured(true);
        button.setText(tr("Sblocca archivio"));
        button.setEnabled(started&&deviceSecure()&&request==null);
        button.setOnClickListener(v->authenticate(Action.UNLOCK));
        block.addView(button);
        return block;
    }
    private int dp(int px){return Math.round(px*host.getResources().getDisplayMetrics().density);}

    void showSettings(){
        if(!mayShowArchive()||!started||request!=null)return;
        dismissSettings();
        String explanation=enabled
            ? "CartaScan verifica la tua identità quando riapri l’archivio. Il blocco non cifra i documenti e non protegge le copie esportate."
            : "Usa il PIN, la password o la biometria del dispositivo per aprire l’archivio. Il blocco non cifra i documenti.";
        AlertDialog.Builder ui=new AlertDialog.Builder(host).setTitle(tr("Blocco archivio")).setMessage(tr(explanation))
            .setNegativeButton(tr("Chiudi"),null);
        if(!deviceSecure())ui.setMessage(tr(explanation)+"\n\n"+tr("Configura prima un blocco schermo nelle Impostazioni di Android."));
        else ui.setPositiveButton(tr(enabled?"Disattiva con verifica":"Attiva con verifica"),
            (d,w)->authenticate(enabled?Action.DISABLE:Action.ENABLE));
        settings=ui.create();settings.show();
    }

    private void authenticate(Action action){
        if(!started||closed||request!=null||!deviceSecure())return;
        if(action!=Action.UNLOCK&&!mayShowArchive())return;
        dismissSettings();
        detail=null;
        request=action;
        int token=++revision;
        try{
            if(Build.VERSION.SDK_INT>=30){
                int auth=BiometricManager.Authenticators.BIOMETRIC_STRONG|BiometricManager.Authenticators.DEVICE_CREDENTIAL;
                CancellationSignal stop=new CancellationSignal();
                signal=stop;
                new BiometricPrompt.Builder(host)
                    .setTitle(tr("Verifica per CartaScan"))
                    .setSubtitle(tr(action==Action.UNLOCK?"Sblocca l’archivio":(action==Action.ENABLE?"Attiva il blocco archivio":"Disattiva il blocco archivio")))
                    .setAllowedAuthenticators(auth)
                    .build().authenticate(stop,host.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                        @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult success){
                            if(!closed&&token==revision&&request==action)complete(action);
                        }
                        @Override public void onAuthenticationError(int code,CharSequence reason){
                            if(!closed&&token==revision&&request==action)reject(action,"Verifica non completata. Riprova.");
                        }
                    });
            }else{
                Intent intent=keyguard.createConfirmDeviceCredentialIntent(tr("Verifica per CartaScan"),tr("Usa il blocco schermo del dispositivo."));
                if(intent==null){reject(action,"Blocco schermo di Android non disponibile.");return;}
                awaitingCredential=true;
                host.startActivityForResult(intent,CREDENTIAL_REQUEST);
            }
            if(action==Action.UNLOCK)refresh();
        }catch(RuntimeException unavailable){
            reject(action,"Verifica Android non disponibile. Riprova dalle impostazioni del dispositivo.");
        }
    }

    boolean onActivityResult(int requestCode,int resultCode){
        if(requestCode!=CREDENTIAL_REQUEST)return false;
        // Never trust a stale result after recreation, or a duplicate result.
        if(closed||!awaitingCredential||request==null)return true;
        Action action=request;
        awaitingCredential=false;
        if(resultCode!=Activity.RESULT_OK||!deviceSecure()){
            reject(action,"Verifica non completata. Riprova.");
            return true;
        }
        if(started)complete(action);
        else{
            cancelRequest();
            resultWhenStarted=action;
        }
        return true;
    }

    private void complete(Action action){
        cancelRequest();
        if(!started||closed||!deviceSecure()){
            reject(action,"Verifica Android non disponibile. Riprova.");
            return;
        }
        if(action==Action.ENABLE||action==Action.DISABLE){
            boolean target=action==Action.ENABLE;
            if(!preferences.edit().putBoolean(ENABLED,target).commit()){
                reject(action,"Impossibile salvare l’impostazione.");
                return;
            }
            enabled=target;
        }
        unlocked=true;
        detail=null;
        refresh();
    }
    private void reject(Action action,String message){
        cancelRequest();
        detail=message;
        if(action==Action.UNLOCK)unlocked=false;
        refresh();
        if(action!=Action.UNLOCK&&started&&mayShowArchive()&&!host.isFinishing()){
            AlertDialog dialog=new AlertDialog.Builder(host).setMessage(tr(message)).setPositiveButton("OK",null).create();
            settings=dialog;dialog.show();
        }
    }
}
