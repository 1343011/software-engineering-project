package com.example.campuslostfound;
import android.content.Intent;
import androidx.appcompat.app.AppCompatActivity;
final class AdminGate {
    private static boolean unlocked;
    static boolean authorized(){return unlocked;}
    static void lock(){unlocked=false;}
    static void open(AppCompatActivity activity){
        lock();AccountGate.requireAdmin(activity,()->{unlocked=true;activity.startActivity(new Intent(activity,ManageActivity.class));});
    }
}
