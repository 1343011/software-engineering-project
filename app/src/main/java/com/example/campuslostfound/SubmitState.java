package com.example.campuslostfound;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.concurrent.Callable;

/** 保存送出中的狀態與結果，畫面旋轉重建後仍能接續，避免重複送出或漏掉結果。 */
public final class SubmitState extends ViewModel {
    static final class Status {
        final boolean busy;
        final Long id;          // 成功時的編號
        final Exception error;  // 失敗原因
        private Status(boolean busy, Long id, Exception error) { this.busy=busy; this.id=id; this.error=error; }
    }
    private static final Status IDLE = new Status(false, null, null);
    private final MutableLiveData<Status> status = new MutableLiveData<>(IDLE);

    LiveData<Status> status() { return status; }
    /** 送出中或已成功時，都不可再次送出。 */
    boolean locked() { Status s=status.getValue(); return s!=null && (s.busy || s.id!=null); }
    void clearError() { status.setValue(IDLE); }

    void run(Callable<Long> work) {
        if (locked()) return;
        status.setValue(new Status(true, null, null));
        new Thread(() -> {
            Status done;
            try { done = new Status(false, work.call(), null); }
            catch (Exception e) { done = new Status(false, null, e); }
            status.postValue(done);
        }).start();
    }
}
