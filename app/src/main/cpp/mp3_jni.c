#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "shine.h"
typedef struct { shine_t encoder; int samples; } mp3_state;
JNIEXPORT jlong JNICALL Java_org_shiva_video_Mp3Export_create(JNIEnv *env,jclass cls,jint rate,jint channels) {
    (void)env;(void)cls;
    if(channels<1 || channels>2)return 0;
    shine_config_t cfg={0};shine_set_config_mpeg_defaults(&cfg.mpeg);
    cfg.wave.channels=channels;cfg.wave.samplerate=rate;
    cfg.mpeg.mode=channels==1?SHINE_MONO:SHINE_JOINT_STEREO;
    cfg.mpeg.bitrate=rate>=32000?192:96;
    cfg.mpeg.quality=1;
    if(shine_check_config(rate,cfg.mpeg.bitrate)<0)return 0;
    mp3_state *s=calloc(1,sizeof(*s));if(!s)return 0;
    s->encoder=shine_initialise(&cfg);if(!s->encoder){free(s);return 0;}
    s->samples=shine_samples_per_pass(s->encoder)*channels;
    return (jlong)(intptr_t)s;
}
JNIEXPORT jint JNICALL Java_org_shiva_video_Mp3Export_blockSize(JNIEnv *env,jclass cls,jlong handle){
    (void)env;(void)cls;mp3_state *s=(mp3_state*)(intptr_t)handle;return s?s->samples:0;
}
static jbyteArray result(JNIEnv *env,unsigned char *data,int written){
    if(written<0||(!data&&written>0)){jclass e=(*env)->FindClass(env,"java/io/IOException");(*env)->ThrowNew(env,e,"MP3 encoder failed");return NULL;}
    jbyteArray out=(*env)->NewByteArray(env,written);if(out&&written)(*env)->SetByteArrayRegion(env,out,0,written,(jbyte*)data);return out;
}
JNIEXPORT jbyteArray JNICALL Java_org_shiva_video_Mp3Export_encode(JNIEnv *env,jclass cls,jlong handle,jshortArray pcm){
    (void)cls;mp3_state *s=(mp3_state*)(intptr_t)handle; if(!s||!pcm||(*env)->GetArrayLength(env,pcm)!=s->samples)return NULL;
    jshort *samples=(*env)->GetShortArrayElements(env,pcm,NULL);if(!samples)return NULL;
    int written=0;unsigned char* bytes=shine_encode_buffer_interleaved(s->encoder,(const int16_t*)samples,&written);
    (*env)->ReleaseShortArrayElements(env,pcm,samples,JNI_ABORT);return result(env,bytes,written);
}
JNIEXPORT jbyteArray JNICALL Java_org_shiva_video_Mp3Export_flush(JNIEnv *env,jclass cls,jlong handle){
    (void)cls;mp3_state *s=(mp3_state*)(intptr_t)handle;if(!s)return NULL;
    int written=0;unsigned char* bytes=shine_flush(s->encoder,&written);return result(env,bytes,written);
}
JNIEXPORT void JNICALL Java_org_shiva_video_Mp3Export_release(JNIEnv *env,jclass cls,jlong handle){
    (void)env;(void)cls;mp3_state *s=(mp3_state*)(intptr_t)handle;if(s){shine_close(s->encoder);free(s);}
}
