package com.philosophicalhacker.lib;


interface ReactiveEmitter<T> {
    void onError(Throwable error);
    void onLoadFinished(T data);
}
