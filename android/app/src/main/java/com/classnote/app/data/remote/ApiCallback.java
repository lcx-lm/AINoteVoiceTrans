package com.classnote.app.data.remote;

public interface ApiCallback<T> {

    void onSuccess(T data);

    void onError(ApiException error);
}
