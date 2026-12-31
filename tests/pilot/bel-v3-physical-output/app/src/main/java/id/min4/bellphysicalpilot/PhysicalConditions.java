package id.min4.bellphysicalpilot;
import android.content.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
final class PhysicalConditions {
    static boolean offline(Context c){try{
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        if(cm==null||cm.getActiveNetwork()!=null)return false;
        for(Network n:cm.getAllNetworks()){NetworkCapabilities cap=cm.getNetworkCapabilities(n);if(cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return false;}
        return Settings.Global.getInt(c.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0)==1;
    }catch(RuntimeException e){return false;}}
    static boolean screenOff(Context c){PowerManager p=c.getSystemService(PowerManager.class);return p!=null&&!p.isInteractive();}
    static boolean screenOn(Context c){PowerManager p=c.getSystemService(PowerManager.class);return p!=null&&p.isInteractive();}
    static String states(Context c){PowerManager p=c.getSystemService(PowerManager.class);if(p==null)return "interactive=-1 idle=-1 power_save=-1 offline="+(offline(c)?1:0);return "interactive="+(p.isInteractive()?1:0)+" idle="+(p.isDeviceIdleMode()?1:0)+" power_save="+(p.isPowerSaveMode()?1:0)+" offline="+(offline(c)?1:0);}
}
