#include "shine.h"
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <math.h>
int main(int argc, char **argv) {
  if(argc!=2) return 1;
  shine_config_t cfg={0};
  shine_set_config_mpeg_defaults(&cfg.mpeg);
  cfg.wave.channels=1; cfg.wave.samplerate=44100;
  cfg.mpeg.mode=SHINE_MONO; cfg.mpeg.bitrate=96; cfg.mpeg.quality=1;
  if(shine_check_config(cfg.wave.samplerate,cfg.mpeg.bitrate)<0) return 2;
  shine_t enc=shine_initialise(&cfg);
  if(!enc) return 3;
  int n=shine_samples_per_pass(enc), bytes=0;
  int16_t *pcm=calloc(n,sizeof(*pcm)); FILE *f=fopen(argv[1],"wb");
  if(!pcm||!f) return 4;
  for(int j=0;j<40;j++) {
    for(int k=0;k<n;k++) pcm[k]=(int16_t)(9000*sin((j*n+k)*440.0*6.28318530718/44100.0));
    unsigned char *p=shine_encode_buffer_interleaved(enc,pcm,&bytes);
    if(bytes>0 && fwrite(p,1,bytes,f)!=(size_t)bytes) return 5;
  }
  unsigned char *p=shine_flush(enc,&bytes);
  if(bytes>0) fwrite(p,1,bytes,f);
  shine_close(enc); free(pcm); return fclose(f)!=0;
}
