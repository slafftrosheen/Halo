package com.halo.app.wasm;
import com.halo.app.wasm.ICommandReceipt;
oneway interface IOfflineCommand {
    void execute(int language, in byte[] source, in byte[] stdinBytes, ICommandReceipt result);
    void cancel();
}
