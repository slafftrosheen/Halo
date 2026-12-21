// B2 preview1 command adapter. No libc-WASI, path resolution, host descriptors or sockets.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "wasm_export.h"
#include <sys/resource.h>
#include <stdio.h>
#include <unistd.h>

// Process-lifetime limits; never relax a lower inherited limit. Failure is terminal.
static int cap(int resource, rlim_t maximum) {
    struct rlimit limit;
    if (getrlimit(resource, &limit)) return 0;
    if (limit.rlim_max > maximum) limit.rlim_max = maximum;
    if (limit.rlim_cur > limit.rlim_max) limit.rlim_cur = limit.rlim_max;
    return !setrlimit(resource, &limit) && !getrlimit(resource, &limit) && limit.rlim_max <= maximum;
}
JNIEXPORT jboolean JNICALL Java_com_halo_app_wasm_CommandNative_installLimits(JNIEnv *j, jobject self) {
#if defined(RLIMIT_CPU) && defined(RLIMIT_AS) && defined(RLIMIT_NPROC)
    const rlim_t bytes = 768UL * 1024 * 1024;
    if (!cap(RLIMIT_CPU, 4) || !cap(RLIMIT_AS, bytes) || !cap(RLIMIT_NPROC, 0)) return JNI_FALSE;
    // Lowering RLIMIT_AS does not unmap inherited ART/zygote reservations.
    FILE *f = fopen("/proc/self/statm", "r");
    if (!f) return JNI_FALSE;
    unsigned long long pages; long page_size = sysconf(_SC_PAGESIZE);
    int ok = fscanf(f, "%llu", &pages) == 1 && page_size > 0 && pages <= bytes / page_size;
    fclose(f);
    return ok ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

#define SOURCE_MAX 32768
#define IO_MAX 16384
#define STACK_BYTES (256 * 1024)
#define POOL_BYTES (128 * 1024 * 1024)
// Single-use process, no guest threads. No guest address survives a host call.
static char source[SOURCE_MAX + 1];
static uint8_t input[IO_MAX], output[IO_MAX];
static uint32_t input_n, pos, used, argc_;
static const char *argv_[6];
static int exited, exit_ok, overflow;

static void *span(wasm_exec_env_t e, uint64_t off, uint64_t len) {
    wasm_module_inst_t m = wasm_runtime_get_module_inst(e);
    if (off > UINT32_MAX || len > UINT32_MAX || !wasm_runtime_validate_app_addr(m, off, len)) return NULL;
    return wasm_runtime_addr_app_to_native(m, off);
}
static int put32(wasm_exec_env_t e, uint64_t off, uint32_t n) {
    void *p = span(e, off, 4); if (!p) return 0; memcpy(p, &n, 4); return 1;
}
static void denied(wasm_exec_env_t e, uint64_t *a) { a[0] = 76; } // NOTCAPABLE
static void badfd(wasm_exec_env_t e, uint64_t *a) { a[0] = 8; }
static void sizes(wasm_exec_env_t e, uint64_t *a) {
    uint32_t bytes = 0; for (unsigned i=0;i<argc_;i++) bytes += strlen(argv_[i])+1;
    a[0] = put32(e,a[0],argc_) && put32(e,a[1],bytes) ? 0 : 21;
}
static void args_get(wasm_exec_env_t e, uint64_t *a) {
    uint64_t base=a[0], off=a[1];
    for(unsigned i=0;i<argc_;i++) {
        size_t n=strlen(argv_[i])+1; void *p=span(e,off,n);
        if(!p || !put32(e,base+4*i,(uint32_t)off)){a[0]=21;return;}
        memcpy(p,argv_[i],n); off+=n;
    }
    a[0]=0;
}
static void no_env(wasm_exec_env_t e,uint64_t *a){a[0]=0;}
static void env_sizes(wasm_exec_env_t e,uint64_t *a){a[0]=put32(e,a[0],0)&&put32(e,a[1],0)?0:21;}
static void clock_value(wasm_exec_env_t e,uint64_t *a, int resolution){
    if(a[0]>1){a[0]=28;return;} clockid_t id=a[0]?CLOCK_MONOTONIC:CLOCK_REALTIME;
    struct timespec ts; void *p=span(e,a[resolution?1:2],8);
    if(!p || (resolution?clock_getres(id,&ts):clock_gettime(id,&ts))){a[0]=21;return;}
    uint64_t n=(uint64_t)ts.tv_sec*1000000000u+ts.tv_nsec;memcpy(p,&n,8);a[0]=0;
}
static void clock_time(wasm_exec_env_t e,uint64_t *a){clock_value(e,a,0);}
static void clock_res(wasm_exec_env_t e,uint64_t *a){clock_value(e,a,1);}
static void rng(wasm_exec_env_t e,uint64_t *a){
    if(a[1]>IO_MAX){a[0]=28;return;} void *p=span(e,a[0],a[1]);
    if(!p){a[0]=21;return;} arc4random_buf(p,a[1]); a[0]=0;
}
static void fdstat(wasm_exec_env_t e,uint64_t *a){
    if(a[0]>2){a[0]=8;return;} uint8_t *p=span(e,a[1],24);if(!p){a[0]=21;return;}
    memset(p,0,24);p[0]=2;uint64_t rights=a[0]?64:2;memcpy(p+8,&rights,8);a[0]=0;
}
// CPython fstats its streams during initialization. Describe virtual character devices only.
static void filestat(wasm_exec_env_t e,uint64_t *a){
    if(a[0]>2){a[0]=8;return;} uint8_t *p=span(e,a[1],64);if(!p){a[0]=21;return;}
    memset(p,0,64);p[16]=2;p[24]=1;a[0]=0;
}
static void io(wasm_exec_env_t e,uint64_t *a,int writing){
    if(writing?(a[0]!=1 && a[0]!=2):a[0]!=0){a[0]=8;return;}
    uint32_t count=(uint32_t)a[2], done=0;
    if(count>1024){a[0]=28;return;}
    for(uint32_t i=0;i<count;i++){
        uint32_t v[2];void *entry=span(e,(uint64_t)(uint32_t)a[1]+8*i,8);if(!entry){a[0]=21;return;}
        memcpy(v,entry,8);uint32_t n=v[1];if(!n) continue;
        if(writing && n>IO_MAX-used){overflow=1;wasm_runtime_set_exception(wasm_runtime_get_module_inst(e),"output limit");return;}
        if(!writing && n>input_n-pos)n=input_n-pos;
        if(!n)break;
        void *p=span(e,v[0],n);if(!p){a[0]=21;return;}
        if(writing){memcpy(output+used,p,n);used+=n;}else{memcpy(p,input+pos,n);pos+=n;}
        done+=n;
    }
    a[0]=put32(e,a[3],done)?0:21;
}
static void rd(wasm_exec_env_t e,uint64_t *a){io(e,a,0);}
static void wr(wasm_exec_env_t e,uint64_t *a){io(e,a,1);}
static void finish(wasm_exec_env_t e,uint64_t *a){exited=1;exit_ok=(uint32_t)a[0]==0;wasm_runtime_set_exception(wasm_runtime_get_module_inst(e),"command exit");}
#define FN(n,f,s) {#n,(void*)f,s,NULL}
#define NO(n,s) FN(n,denied,s)
static NativeSymbol imports[]={
 FN(args_get,args_get,"(ii)i"), FN(args_sizes_get,sizes,"(ii)i"), FN(environ_get,no_env,"(ii)i"), FN(environ_sizes_get,env_sizes,"(ii)i"),
 FN(clock_time_get,clock_time,"(iIi)i"), FN(clock_res_get,clock_res,"(ii)i"), FN(random_get,rng,"(ii)i"), FN(proc_exit,finish,"(i)"),
 FN(fd_read,rd,"(iiii)i"), FN(fd_write,wr,"(iiii)i"), FN(fd_fdstat_get,fdstat,"(ii)i"), FN(fd_prestat_get,badfd,"(ii)i"), FN(fd_prestat_dir_name,badfd,"(iii)i"),
 NO(fd_close,"(i)i"),NO(fd_advise,"(iIIi)i"),NO(fd_allocate,"(iII)i"),NO(fd_datasync,"(i)i"),NO(fd_fdstat_set_flags,"(ii)i"),FN(fd_filestat_get,filestat,"(ii)i"),NO(fd_filestat_set_size,"(iI)i"),NO(fd_filestat_set_times,"(iIIi)i"),NO(fd_pread,"(iiiIi)i"),NO(fd_pwrite,"(iiiIi)i"),NO(fd_readdir,"(iiiIi)i"),NO(fd_seek,"(iIii)i"),NO(fd_sync,"(i)i"),NO(fd_tell,"(ii)i"),
 NO(path_create_directory,"(iii)i"),NO(path_filestat_get,"(iiiii)i"),NO(path_filestat_set_times,"(iiiiIIi)i"),NO(path_link,"(iiiiiii)i"),NO(path_open,"(iiiiiIIii)i"),NO(path_readlink,"(iiiiii)i"),NO(path_remove_directory,"(iii)i"),NO(path_rename,"(iiiiii)i"),NO(path_symlink,"(iiiii)i"),NO(path_unlink_file,"(iii)i"),NO(poll_oneoff,"(iiii)i"),NO(sched_yield,"()i"),NO(sock_accept,"(iii)i"),NO(sock_recv,"(iiiiii)i"),NO(sock_send,"(iiiii)i"),NO(sock_shutdown,"(ii)i")
};
// Called only by the single-use isolated service after checking APK asset digest.
JNIEXPORT jbyteArray JNICALL Java_com_halo_app_wasm_CommandNative_invoke(JNIEnv *j,jobject self,jint lang,jbyteArray mod,jbyteArray src,jbyteArray in){
    if(!mod||!src||!in||(lang!=1 && lang!=2))return NULL;
    int nm=(*j)->GetArrayLength(j,mod), ns=(*j)->GetArrayLength(j,src), ni=(*j)->GetArrayLength(j,in);
    if(nm!=(lang==1?26267204:1571399)||ns<1||ns>SOURCE_MAX||ni>IO_MAX)return NULL;
    uint8_t *module=malloc(nm),*pool=malloc(POOL_BYTES); int initialized=0; uint8_t status=3;
    wasm_module_t m=NULL; wasm_module_inst_t instance=NULL; wasm_exec_env_t env=NULL;
    if(!module||!pool)goto cleanup;
    (*j)->GetByteArrayRegion(j,mod,0,nm,(jbyte*)module);if((*j)->ExceptionCheck(j))goto cleanup;
    (*j)->GetByteArrayRegion(j,src,0,ns,(jbyte*)source);if((*j)->ExceptionCheck(j)||memchr(source,0,ns))goto cleanup;
    (*j)->GetByteArrayRegion(j,in,0,ni,(jbyte*)input);if((*j)->ExceptionCheck(j))goto cleanup;
    source[ns]=0;input_n=ni; argv_[argc_++]=lang==1?"python":"qjs";
    if(lang==1){argv_[argc_++]="-I";argv_[argc_++]="-S";} argv_[argc_++]=lang==1?"-c":"-e";argv_[argc_++]=source;
    RuntimeInitArgs init={0};init.mem_alloc_type=Alloc_With_Pool; init.mem_alloc_option.pool.heap_buf=pool;init.mem_alloc_option.pool.heap_size=POOL_BYTES;
    if(!(initialized=wasm_runtime_full_init(&init)))goto cleanup;
    if(!wasm_runtime_register_natives_raw("wasi_snapshot_preview1",imports,sizeof(imports)/sizeof(*imports)))goto cleanup;
    char error[160]; m=wasm_runtime_load(module,nm,error,sizeof(error));if(!m)goto cleanup;
    InstantiationArgs limits={.default_stack_size=STACK_BYTES,.host_managed_heap_size=0,.max_memory_pages=1536};
    instance=wasm_runtime_instantiate_ex(m,&limits,error,sizeof(error));if(!instance)goto cleanup;
    env=wasm_runtime_create_exec_env(instance,STACK_BYTES);if(!env)goto cleanup;
    wasm_function_inst_t start=wasm_runtime_lookup_function(instance,"_start");if(!start)goto cleanup;
    uint32_t cells[2]={0};
    int ok=wasm_runtime_call_wasm(env,start,0,cells);
    status = overflow ? 2 : ((exited ? exit_ok : ok) ? 0 : 1);
cleanup:
    if(env)wasm_runtime_destroy_exec_env(env);if(instance)wasm_runtime_deinstantiate(instance);if(m)wasm_runtime_unload(m);if(initialized)wasm_runtime_destroy();free(pool);free(module);
    if((*j)->ExceptionCheck(j))return NULL;
    jbyteArray result=(*j)->NewByteArray(j,1+used);if(!result)return NULL;
    (*j)->SetByteArrayRegion(j,result,0,1,(jbyte*)&status);if((*j)->ExceptionCheck(j))return NULL;
    (*j)->SetByteArrayRegion(j,result,1,used,(jbyte*)output);return (*j)->ExceptionCheck(j)?NULL:result;
}
