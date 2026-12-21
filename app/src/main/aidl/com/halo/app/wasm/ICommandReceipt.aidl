package com.halo.app.wasm;
oneway interface ICommandReceipt {
    void complete(int status, in byte[] output);
}
