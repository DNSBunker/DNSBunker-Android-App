//go:build android

#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <unistd.h>
#include "_cgo_export.h"

JNIEXPORT jlong JNICALL Java_org_dnsbunker_android_core_NativeQuic_nativeCreate(JNIEnv *e,jclass cls,jint fd,jstring ip,jstring peer,jstring roots){
 const char *a=(*e)->GetStringUTFChars(e,ip,0),*b=(*e)->GetStringUTFChars(e,peer,0),*c=(*e)->GetStringUTFChars(e,roots,0);
 if(!a||!b||!c){if(a)(*e)->ReleaseStringUTFChars(e,ip,a);if(b)(*e)->ReleaseStringUTFChars(e,peer,b);if(c)(*e)->ReleaseStringUTFChars(e,roots,c);return 0;}
 jlong result=dnsbunker_create(fd,(char*)a,(char*)b,(char*)c);
 (*e)->ReleaseStringUTFChars(e,ip,a);(*e)->ReleaseStringUTFChars(e,peer,b);(*e)->ReleaseStringUTFChars(e,roots,c);return result;
}
JNIEXPORT jlong JNICALL Java_org_dnsbunker_android_core_NativeQuic_nativeCreateCustom(JNIEnv *e,jclass cls,jint fd,jstring ip,jstring peer,jstring roots,jint port,jstring path){
 const char *a=(*e)->GetStringUTFChars(e,ip,0),*b=(*e)->GetStringUTFChars(e,peer,0),*c=(*e)->GetStringUTFChars(e,roots,0),*d=(*e)->GetStringUTFChars(e,path,0);
 jlong result=0;
 if(a&&b&&c&&d)result=dnsbunker_create_custom(fd,(char*)a,(char*)b,(char*)c,port,(char*)d);
 if(a)(*e)->ReleaseStringUTFChars(e,ip,a);if(b)(*e)->ReleaseStringUTFChars(e,peer,b);if(c)(*e)->ReleaseStringUTFChars(e,roots,c);if(d)(*e)->ReleaseStringUTFChars(e,path,d);
 return result;
}
static jbyteArray query_result(JNIEnv *e,jlong handle,jint kind,jbyteArray query,jint timeout,int timed){
 jsize n=(*e)->GetArrayLength(e,query);if(n<12||n>65535)return NULL;
 jbyte *q=(*e)->GetByteArrayElements(e,query,0);if(!q)return NULL;
 unsigned char *out=malloc(65552);if(!out){(*e)->ReleaseByteArrayElements(e,query,q,JNI_ABORT);return NULL;}
 int size=dnsbunker_query(handle,kind,q,n,out,timeout);(*e)->ReleaseByteArrayElements(e,query,q,JNI_ABORT);
 jbyteArray result=NULL;
 if(size>=29&&size<=65552){int offset=timed?0:17;size-=offset;result=(*e)->NewByteArray(e,size);if(result)(*e)->SetByteArrayRegion(e,result,0,size,(jbyte*)(out+offset));}
 else {const char *message=size==-5?"QUIC certificate time invalid":size==-3?"QUIC certificate verification failed":size==-2?"QUIC timeout":"QUIC connection or response failed";
 jclass error=(*e)->FindClass(e,"java/io/IOException");if(error)(*e)->ThrowNew(e,error,message);}
 free(out);return result;
}
JNIEXPORT jbyteArray JNICALL Java_org_dnsbunker_android_core_NativeQuic_nativeQuery(JNIEnv *e,jclass cls,jlong h,jint k,jbyteArray q,jint t){return query_result(e,h,k,q,t,0);}
JNIEXPORT jbyteArray JNICALL Java_org_dnsbunker_android_core_NativeQuic_nativeQueryTimed(JNIEnv *e,jclass cls,jlong h,jint k,jbyteArray q,jint t){return query_result(e,h,k,q,t,1);}
JNIEXPORT void JNICALL Java_org_dnsbunker_android_core_NativeQuic_nativeClose(JNIEnv *e,jclass cls,jlong handle){dnsbunker_close(handle);}

#include <pthread.h>
static JavaVM* bridge_vm;
static jclass full_class;
static jmethodID protect_method, dns_method, closed_method, check_method;
static pthread_mutex_t bridge_lock=PTHREAD_MUTEX_INITIALIZER;
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm,void* reserved){bridge_vm=vm;return JNI_VERSION_1_6;}
static pthread_key_t bridge_key;
static pthread_once_t bridge_once=PTHREAD_ONCE_INIT;
static void bridge_detach(void* value){if(value&&bridge_vm)(*bridge_vm)->DetachCurrentThread(bridge_vm);}
static void bridge_key_init(void){pthread_key_create(&bridge_key,bridge_detach);}
static JNIEnv* bridge_env(void){
 JNIEnv* env=NULL;if(!bridge_vm)return NULL;
 jint state=(*bridge_vm)->GetEnv(bridge_vm,(void**)&env,JNI_VERSION_1_6);
 if(state==JNI_OK)return env;
 if(state!=JNI_EDETACHED)return NULL;
 pthread_once(&bridge_once,bridge_key_init);
 if((*bridge_vm)->AttachCurrentThreadAsDaemon(bridge_vm,&env,NULL)!=JNI_OK)return NULL;
 pthread_setspecific(bridge_key,(void*)1);
 return env;
}
int bridge_protect(long long token,int fd){JNIEnv* e=bridge_env();if(!e||!full_class)return 0;
 jboolean ok=(*e)->CallStaticBooleanMethod(e,full_class,protect_method,(jlong)token,(jint)fd);
 if((*e)->ExceptionCheck(e)){(*e)->ExceptionClear(e);ok=0;}return ok?1:0;
}
void bridge_closed(long long token){JNIEnv* e=bridge_env();if(!e||!full_class)return;
 (*e)->CallStaticVoidMethod(e,full_class,closed_method,(jlong)token);
 if((*e)->ExceptionCheck(e))(*e)->ExceptionClear(e);
}
static jbyteArray bridge_bytes(JNIEnv* e,void* data,int n){jbyteArray array=(*e)->NewByteArray(e,n);if(array)(*e)->SetByteArrayRegion(e,array,0,n,data);return array;}
static void bridge_free(JNIEnv* e,jobject ref){if(ref)(*e)->DeleteLocalRef(e,ref);}
int bridge_check(long long token,int udp,void* app,int app_port,void* target,int target_port,int length){JNIEnv* e=bridge_env();if(!e||!full_class)return BRIDGE_UNKNOWN;
 jint verdict=BRIDGE_UNKNOWN;jbyteArray from=bridge_bytes(e,app,length),to=from?bridge_bytes(e,target,length):NULL;
 if(to)verdict=(*e)->CallStaticIntMethod(e,full_class,check_method,(jlong)token,(jboolean)udp,from,(jint)app_port,to,(jint)target_port);
 if((*e)->ExceptionCheck(e)){(*e)->ExceptionClear(e);verdict=BRIDGE_UNKNOWN;}
 bridge_free(e,to);bridge_free(e,from);return verdict;
}
int bridge_dns(long long token,void* data,int n,int udp,void* app,int app_port,void* server,int server_port,int length,void* output){JNIEnv* e=bridge_env();if(!e||!full_class)return 0;
 int count=0;jbyteArray answer=NULL,q=bridge_bytes(e,data,n),from=q?bridge_bytes(e,app,length):NULL,to=from?bridge_bytes(e,server,length):NULL;
 if(to)answer=(*e)->CallStaticObjectMethod(e,full_class,dns_method,(jlong)token,q,(jboolean)udp,from,(jint)app_port,to,(jint)server_port);
 if(!(*e)->ExceptionCheck(e)&&answer){count=(*e)->GetArrayLength(e,answer);if(count>=12&&count<=65535)(*e)->GetByteArrayRegion(e,answer,0,count,output);else count=0;}
 if((*e)->ExceptionCheck(e)){(*e)->ExceptionClear(e);count=0;}
 bridge_free(e,answer);bridge_free(e,to);bridge_free(e,from);bridge_free(e,q);return count;
}
JNIEXPORT jboolean JNICALL Java_org_dnsbunker_android_core_NativeFullTunnel_nativeStart(JNIEnv* e,jclass cls,jlong token,jint mtu,jint fd,jboolean guarded,jboolean intercept){
 pthread_mutex_lock(&bridge_lock);
 if(!full_class){full_class=(*e)->NewGlobalRef(e,cls);protect_method=(*e)->GetStaticMethodID(e,cls,"protectSocket","(JI)Z");dns_method=(*e)->GetStaticMethodID(e,cls,"resolveDns","(J[BZ[BI[BI)[B");closed_method=(*e)->GetStaticMethodID(e,cls,"tunnelClosed","(J)V");check_method=(*e)->GetStaticMethodID(e,cls,"checkConnection","(JZ[BI[BI)I");}
 if((*e)->ExceptionCheck(e))(*e)->ExceptionClear(e);
 pthread_mutex_unlock(&bridge_lock);
 if(!full_class||!protect_method||!dns_method||!closed_method||!check_method){if(fd>=0)close(fd);return JNI_FALSE;}
 return dnsbunker_full_start(token,mtu,fd,guarded,intercept)?JNI_TRUE:JNI_FALSE;
}
JNIEXPORT void JNICALL Java_org_dnsbunker_android_core_NativeFullTunnel_nativeStop(JNIEnv* e,jclass cls,jlong token){dnsbunker_full_stop(token);}
