package com.iritech.irissample;

import android.app.Application;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import java.util.Arrays;
import java.util.UUID;
import okhttp3.*;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Own-account, online-only state. Rotation retains the same exchange/event, never staff SQLite. */
public final class StudentQrModel extends AndroidViewModel {
    enum Phase { INITIAL,CHECKING,UNAVAILABLE,READY,PREPARING,CAPTURE,CAPTURING,UPLOADING,UNCERTAIN,SUCCESS,ERROR,EXPIRED,ENDED }
    final MutableLiveData<Phase> state=new MutableLiveData<>(Phase.INITIAL);
    final StudentSession session;
    private final DynamicQrApi api;
    private Call<?> pending;
    private int generation;
    private boolean closed;
    private byte[] photo;
    private String event;
    private long deadline;
    private DynamicQrProtocol.Exchange exchange;
    private DynamicQrProtocol.Receipt receipt;
    public StudentQrModel(@NonNull Application app){this(app,StudentSession.current(app),null);}
    StudentQrModel(Application app,StudentSession captured,DynamicQrApi transport){
        super(app);session=captured;
        if(session==null){api=null;return;}
        OkHttpClient client=session.client.newBuilder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).addInterceptor(chain->{
                    if(!active())throw new java.io.IOException("Student session changed");
                    return chain.proceed(chain.request());}).build();
        api=transport!=null?transport:new Retrofit.Builder().baseUrl(session.server).client(client)
                .callbackExecutor(r->new android.os.Handler(android.os.Looper.getMainLooper()).post(r))
                .addConverterFactory(GsonConverterFactory.create()).build().create(DynamicQrApi.class);
    }
    boolean active(){return !closed&&session!=null&&StudentSession.current(getApplication())==session;}
    private boolean require(){if(active())return true;reset();state.setValue(Phase.ENDED);return false;}
    private void reset(){generation++;if(pending!=null)pending.cancel();pending=null;clearPhoto();exchange=null;receipt=null;event=null;deadline=0;}
    private void clearPhoto(){if(photo!=null)Arrays.fill(photo,(byte)0);photo=null;}
    void checkCapabilities(){
        if(!require())return;Phase phase=state.getValue();
        if(phase==Phase.CHECKING||phase==Phase.PREPARING||phase==Phase.CAPTURING||phase==Phase.UPLOADING)return;
        reset();state.setValue(Phase.CHECKING);Call<DynamicQrProtocol.Capabilities> call=api.capabilities();pending=call;
        int request=generation;call.enqueue(new Callback<DynamicQrProtocol.Capabilities>(){
            public void onResponse(Call<DynamicQrProtocol.Capabilities> c,Response<DynamicQrProtocol.Capabilities> r){
                if(!current(c,request)){closeError(r);return;}pending=null;
                state.setValue(r.isSuccessful()&&DynamicQrProtocol.supported(r.body())?Phase.READY:
                        r.code()==401||r.code()==403?Phase.ENDED:r.isSuccessful()||r.code()==404||r.code()==501?Phase.UNAVAILABLE:Phase.ERROR);
                closeError(r);
            }
            public void onFailure(Call<DynamicQrProtocol.Capabilities> c,Throwable t){if(current(c,request)){pending=null;state.setValue(Phase.ERROR);}}
        });
    }
    void prepare(String qr){
        if(!require()||state.getValue()!=Phase.READY)return;
        String ticket;try{ticket=DynamicQrProtocol.parse(qr);}catch(IllegalArgumentException error){state.setValue(Phase.ERROR);return;}
        reset();event=UUID.randomUUID().toString();state.setValue(Phase.PREPARING);
        long sent=SystemClock.elapsedRealtime();Call<DynamicQrProtocol.Exchange> call=api.prepare(new DynamicQrProtocol.PrepareRequest(ticket,event));pending=call;
        int request=generation;call.enqueue(new Callback<DynamicQrProtocol.Exchange>(){
            public void onResponse(Call<DynamicQrProtocol.Exchange> c,Response<DynamicQrProtocol.Exchange> r){
                if(!current(c,request)){closeError(r);return;}pending=null;
                if(!r.isSuccessful()){closeError(r);fail(r.code()==404||r.code()==501?Phase.UNAVAILABLE:Phase.ERROR);return;}
                try{DynamicQrProtocol.Exchange value=r.body();long expires=DynamicQrProtocol.validateExchange(value,session.studentId,event,sent,SystemClock.elapsedRealtime());
                    exchange=value;deadline=expires;state.setValue(Phase.CAPTURE);
                }catch(IllegalArgumentException error){fail(Phase.ERROR);}
            }
            public void onFailure(Call<DynamicQrProtocol.Exchange> c,Throwable t){if(current(c,request)){pending=null;fail(Phase.ERROR);}}
        });
    }
    private boolean current(Call<?> call,int request){return request==generation&&pending==call&&require();}
    private static void closeError(Response<?> response){if(response.errorBody()!=null)response.errorBody().close();}
    private void fail(Phase value){reset();state.setValue(value);}
    DynamicQrProtocol.Exchange exchange(){return exchange;}
    DynamicQrProtocol.Receipt receipt(){return receipt;}
    boolean capture(){
        if(!require()||state.getValue()!=Phase.CAPTURE||expire())return false;
        state.setValue(Phase.CAPTURING);return true;
    }
    void captureCancelled(){if(require())fail(Phase.ERROR);}
    void captured(String student,String path){
        try{
            if(!require()||state.getValue()!=Phase.CAPTURING||expire())return;
            if(!session.studentId.equals(student))throw new java.io.IOException("Wrong capture identity");
            photo=QrPhotoEvidence.read(getApplication(),path);submit();
        }catch(java.io.IOException|RuntimeException error){fail(Phase.ERROR);}
        finally{QrPhotoEvidence.delete(getApplication(),path);}
    }
    boolean expire(){
        Phase phase=state.getValue();
        if(exchange!=null&&phase!=Phase.SUCCESS&&phase!=Phase.UPLOADING&&SystemClock.elapsedRealtime()>=deadline){fail(Phase.EXPIRED);return true;}
        return false;
    }
    void retry(){if(require()&&state.getValue()==Phase.UNCERTAIN&&!expire()&&photo!=null)submit();}
    private void submit(){
        if(!require()||photo==null||exchange==null||expire())return;
        state.setValue(Phase.UPLOADING);
        MediaType text=MediaType.parse("text/plain; charset=utf-8");
        // RequestBody shares the retained bytes. Do not wipe them while an upload is in flight.
        Call<DynamicQrProtocol.Receipt> call=api.submit(RequestBody.create(text,exchange.exchange_id),RequestBody.create(text,event),
                RequestBody.create(text,DynamicQrProtocol.CAPTURE),MultipartBody.Part.createFormData("photo","capture.jpg",
                        RequestBody.create(MediaType.parse("image/jpeg"),photo)));
        pending=call;int request=generation;call.enqueue(new Callback<DynamicQrProtocol.Receipt>(){
            public void onResponse(Call<DynamicQrProtocol.Receipt> c,Response<DynamicQrProtocol.Receipt> r){
                if(!current(c,request)){closeError(r);return;}pending=null;
                if(!r.isSuccessful()){
                    closeError(r);if(r.code()>=500){state.setValue(Phase.UNCERTAIN);expire();}
                    else fail(r.code()==404||r.code()==501?Phase.UNAVAILABLE:Phase.ERROR);return;
                }
                try{DynamicQrProtocol.validateReceipt(r.body(),exchange);receipt=r.body();clearPhoto();state.setValue(Phase.SUCCESS);}
                catch(IllegalArgumentException error){state.setValue(Phase.UNCERTAIN);expire();}
            }
            public void onFailure(Call<DynamicQrProtocol.Receipt> c,Throwable t){if(current(c,request)){pending=null;state.setValue(Phase.UNCERTAIN);expire();}}
        });
    }
    void sessionChanged(){if(!active()){reset();state.setValue(Phase.ENDED);}}
    @Override protected void onCleared(){closed=true;reset();super.onCleared();}
}
