/* Test double for our binding, not a TLS implementation. Bytes are scripted commands. */
#include <assert.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct Bio { unsigned char bytes[17000]; size_t size; struct Bio *peer; int ended; } Bio;
typedef struct Context { long min, max, mode; uint64_t options, kept; int verify, level, roots; } Context;
typedef struct Connection { Context *ctx; Bio *bio; char host[256]; int error, calls, reads, writes;
    unsigned flags; int ip, sni, cleared_time; long verification; const void *write_pointer; unsigned char frozen[16384]; size_t length; } Connection;
static _Thread_local Connection *awaiting;
/* The thread's error queue, oldest first. */
static _Thread_local unsigned long queue[16];
static _Thread_local int queued, cleared, empty_reads;
/* How many entries a scripted failure leaves. */
static int depth = 2;
static atomic_int alive, contexts, calls, reads, writes, shutdowns, freed, versions;
static char broken[32];
/* NO_PARTIAL_WILDCARDS and NEVER_CHECK_SUBJECT, x509v3.h. */
#define HOST_FLAGS (0x4 | 0x20)
static void entered(void) { assert(awaiting == NULL); atomic_fetch_add(&calls,1); }
/* A call the test or the environment asked to fail leaves three errors, as a library may. */
static int fails(const char *call) { const char *env=getenv("TLS_FAKE_FAIL");

 if(strcmp(broken,call) && !(env && !strcmp(env,call))) return 0;
 if(!getenv("TLS_FAKE_QUIET")) { queue[0]=41; queue[1]=42; queue[2]=43; queued=3; }
 return 1;
}
static void errors(unsigned long code) { for(int i=0;i<depth;i++) queue[i]=code+1000*i; queued=depth; }
/* Each step that may queue errors starts from a queue cleared since the last such step. */
static void step(void) { entered(); assert(cleared); cleared=0; }
static int answer(Connection *s, int error) { assert(!awaiting); awaiting = s; s->error = error; return 0; }
unsigned int OPENSSL_version_major(void) { entered(); const char *major=getenv("TLS_FAKE_MAJOR"); return major?atoi(major):4; }
const char *OpenSSL_version(int type) { entered(); (void)type; atomic_fetch_add(&versions,1); const char *text=getenv("TLS_FAKE_TEXT"); return text?text:"OpenSSL 4 test double"; }
const void *TLS_client_method(void) { entered(); return (void *)1; }
/* The library needs these; the programs run with it never take the server's side. */
const void *TLS_server_method(void) { abort(); }
int SSL_accept(void *s) { (void)s; abort(); }
void SSL_certs_clear(void *s) { (void)s; abort(); }
void *SSL_CTX_new(const void *method) { step(); assert(method); if(fails("SSL_CTX_new")) return NULL;
 assert(atomic_fetch_add(&contexts,1)==0); Context *c=calloc(1,sizeof(Context));
 /* A documented configuration can be stricter in versions/level, or enable unwanted options. */
 c->min=0x304; c->max=0x304; c->level=3;
 /* Or laxer in all three, with no ceiling at all. */
 const char *lax=getenv("TLS_FAKE_LAX"); if(lax) { c->min=0x301; c->max=0; c->level=0; }
 /* Or one the system holds at TLS 1.2, or one that reaches past TLS 1.3. */
 const char *cap=getenv("TLS_FAKE_CAP"); if(cap) { c->min=0x303; c->max=!strcmp(cap,"tls12")?0x303:0x305; }
 /* What the system set beside those, which stays as it was. */
 c->kept=lax?0:1;
 c->options=c->kept|(1UL<<7)|(1UL<<2)|(1UL<<18)|(1UL<<3);
 return c; }
void SSL_CTX_free(Context *c) { entered(); assert(c); atomic_fetch_add(&freed,1); free(c); }
int SSL_CTX_set_default_verify_paths(Context *c) { entered(); if(fails("paths")) return 0; c->roots++; return 1; }
void SSL_CTX_set_verify(Context *c,int mode,void *callback) { entered(); assert(!callback); c->verify=mode; }
long SSL_CTX_ctrl(Context *c,int op,long value,void *p) { entered(); assert(!p); switch(op) {
 case 33: c->mode |= value; return c->mode;
 case 130: return c->min; case 131: return c->max;
 case 123: assert(value>=c->min); if(fails("min")) return 0; c->min=value; return 1;
 case 124: assert(!c->max || value<=c->max); if(fails("max")) return 0; c->max=value; return 1; default: abort(); } }
uint64_t SSL_CTX_set_options(Context *c,uint64_t flags) { entered(); return c->options |= flags; }
uint64_t SSL_CTX_clear_options(Context *c,uint64_t flags) { entered(); return c->options &= ~flags; }
int SSL_CTX_get_security_level(Context *c) { entered(); return c->level; }
void SSL_CTX_set_security_level(Context *c,int level) { entered(); assert(level>=c->level); c->level=level; }
void *SSL_new(Context *c) { step(); if(fails("SSL_new")) return NULL; assert(c->roots==1 && c->verify==1 && c->level>=2);
 assert(c->min>=0x303 && c->min<=c->max && c->max<=0x304 && c->mode==4);
 assert(c->options==(c->kept|(1UL<<30)|(1UL<<17)));
 Connection *s=calloc(1,sizeof(*s)); s->ctx=c; atomic_fetch_add(&alive,1); return s; }
void SSL_free(Connection *s) { entered(); assert(s); free(s->bio); free(s); atomic_fetch_sub(&alive,1); }
void SSL_set_bio(Connection *s,Bio *read,Bio *write) { entered(); assert(read==write); s->bio=read; }
void *SSL_get0_param(Connection *s) { entered(); return s; }
int X509_VERIFY_PARAM_clear_flags(Connection *s,unsigned long flags) { entered(); assert(flags==0x200002); if(fails("clear_flags")) return 0; s->cleared_time=1; return 1; }
void X509_VERIFY_PARAM_set_hostflags(Connection *s,unsigned int flags) { entered(); s->flags=flags; }
int X509_VERIFY_PARAM_set1_host(Connection *s,const char *host,size_t length) { entered(); if(fails("set1_host")) return 0; assert(length<sizeof(s->host)); memcpy(s->host,host,length); return 1; }
/* The real library looks at no common name for an address, so only these tell which flags came. */
int X509_check_host(void *c,const char *n,size_t l,unsigned int f,char **p) { entered(); assert(c && n && l==strlen(n) && f==HOST_FLAGS && !p); return fails("check_host")?-1:1; }
int X509_check_ip(void *c,const unsigned char *ip,size_t l,unsigned int f) { entered(); assert(c && ip && (l==4||l==16) && f==HOST_FLAGS); return fails("check_ip")?0:1; }
int X509_VERIFY_PARAM_set1_ip(Connection *s,const unsigned char *ip,size_t length) { entered(); assert(ip && (length==4||length==16)); if(fails("set1_ip")) return 0; s->ip=1; strcpy(s->host,"good"); return 1; }
long SSL_ctrl(Connection *s,int op,long type,void *name) { entered(); assert(op==55 && type==0 && !strcmp(name,s->host)); if(fails("sni")) return 0; s->sni=1; return 1; }
int BIO_new_bio_pair(Bio **a,size_t na,Bio **b,size_t nb) { entered(); assert(na==16645 && nb==16384); if(fails("bio_pair")) return 0;
 *a=calloc(1,sizeof(Bio)); *b=calloc(1,sizeof(Bio)); (*a)->peer=*b; (*b)->peer=*a; return 1; }
int BIO_free(Bio *b) { entered(); free(b); return 1; }
int BIO_write_ex(Bio *b,const void *input,size_t length,size_t *written) { entered(); Bio *p=b->peer;
 size_t n=length<sizeof(p->bytes)-p->size?length:sizeof(p->bytes)-p->size;
 memcpy(p->bytes+p->size,input,n); p->size+=n; *written=n; return n!=0; }
int BIO_read_ex(Bio *b,void *output,size_t length,size_t *read) { entered(); if(fails("bio_read")) return 0; size_t n=length<b->size?length:b->size;
 memcpy(output,b->bytes,n); memmove(b->bytes,b->bytes+n,b->size-n); b->size-=n; *read=n; return n!=0; }
size_t BIO_ctrl_pending(Bio *b) { entered(); return b->size; }
long BIO_ctrl(Bio *b,int op,long value,void *p) { entered(); assert(op==142 && !value && !p); if(fails("bio_ctrl")) return 0; b->peer->ended=1; return 1; }
int SSL_connect(Connection *s) { step(); assert(s->flags==HOST_FLAGS && s->cleared_time); assert(s->sni==!s->ip); s->calls++;
 if(!strcmp(s->host,"verify-bad")) { s->verification=20; return 1; }
 if(!strcmp(s->host,"connect-read") && s->calls==1) return answer(s,2);
 if(!strcmp(s->host,"connect-write") && s->calls==1) { s->bio->peer->bytes[s->bio->peer->size++]='h'; return answer(s,3); }
 /* More output than one record buffer of the caller's holds. */
 if(!strcmp(s->host,"big-output")) { Bio *net=s->bio->peer; memset(net->bytes,'b',sizeof(net->bytes)); net->size=sizeof(net->bytes); return 1; }
 /* A verification code the library has no text for, which its documentation rules out. */
 if(!strcmp(s->host,"no-reason")) { s->verification=99; errors(73); return answer(s,1); }
 if(!strncmp(s->host,"fail",4)) { s->verification=!strcmp(s->host,"fail-weak-signature")?68:20; errors(73); return answer(s,1); }
 return 1; }
int SSL_get_error(Connection *s,int ret) { assert(awaiting==s && ret<=0); awaiting=NULL; return s->error; }
int SSL_read_ex(Connection *s,void *output,size_t length,size_t *read) { step(); atomic_fetch_add(&reads,1); s->reads++;
 if(!strcmp(s->host,"read-output") && s->reads==1) { s->bio->peer->bytes[s->bio->peer->size++]='r'; return answer(s,3); }
 if(!strcmp(s->host,"read-fatal")) { errors(99); return answer(s,1); }
 if(s->bio->size) { unsigned char action=s->bio->bytes[0]; memmove(s->bio->bytes,s->bio->bytes+1,--s->bio->size);
  if(action=='e') return answer(s,6);
  if(action=='n') return answer(s,2);
  assert(length); *(unsigned char *)output=action; *read=1; return 1; }
 if(s->bio->ended) { errors(88); return answer(s,1); }
 return answer(s,2); }
int SSL_write_ex(Connection *s,const void *input,size_t length,size_t *written) { step(); atomic_fetch_add(&writes,1); assert(length<=16384); s->writes++;
 if(!strcmp(s->host,"write-fatal")) { errors(77); return answer(s,1); }
 if(s->write_pointer) { assert(input==s->write_pointer && length==s->length && !memcmp(input,s->frozen,length)); }
 if(s->writes==1 && !strncmp(s->host,"write-",6)) { s->write_pointer=input; s->length=length; memcpy(s->frozen,input,length); return answer(s,!strcmp(s->host,"write-input")?2:3); }
 s->write_pointer=NULL; *written=length; return 1; }
int SSL_shutdown(Connection *s) { step(); atomic_fetch_add(&shutdowns,1);
 if(!strcmp(s->host,"shutdown-fatal")) { errors(66); answer(s,1); return -1; }
 s->bio->peer->bytes[s->bio->peer->size++]='c'; return 0; }
long SSL_get_verify_result(Connection *s) { entered(); return s->verification; }
void *SSL_get0_peer_certificate(Connection *s) { entered(); return !strcmp(s->host,"no-certificate")?NULL:(void *)1; }
void ERR_clear_error(void) { entered(); queued=0; cleared=1; empty_reads=0; }
unsigned long ERR_get_error(void) { entered(); if(!queued) { assert(++empty_reads<100); return 0; }
 unsigned long value=queue[0]; memmove(queue,queue+1,sizeof(queue[0])*--queued); return value; }
unsigned long ERR_peek_error(void) { entered(); return queued ? queue[0] : 0; }
unsigned long ERR_peek_last_error(void) { entered(); return queued ? queue[queued-1] : 0; }
void ERR_error_string_n(unsigned long code,char *buffer,size_t length) { entered(); snprintf(buffer,length,"scripted reason %lu",code); }
const char *X509_verify_cert_error_string(long code) { entered(); if(code==99) return NULL; if(code==62) return "scripted name mismatch"; if(code==64) return "scripted address mismatch"; assert(code==20||code==68); return code==68?"CA signature digest algorithm too weak":"scripted issuer answer"; }
void *SSL_get_current_cipher(Connection *s) { entered(); return !strcmp(s->host,"custom-cipher")?(void *)2:(void *)1; }
const char *SSL_CIPHER_standard_name(const void *cipher) { entered(); assert(cipher); return cipher==(void *)2?NULL:"TLS_AES_128_GCM_SHA256"; }
const char *SSL_get_version(Connection *s) { entered(); (void)s; return "TLSv1.3"; }
void *SSL_get_session(Connection *s) { entered(); return !strcmp(s->host,"no-session")?NULL:s; }
const unsigned char *SSL_SESSION_get_id(const void *session,unsigned int *length) { entered(); assert(session); *length=3; return (const unsigned char *)"id!"; }
int SSL_pending(Connection *s) { entered(); return !strcmp(s->host,"pending")?7:0; }
int tls_test_alive(void) { return atomic_load(&alive); }
/* 0 library calls, 1 reads, 2 writes, 3 shutdowns, 4 errors left on this thread, 5 contexts alive,
   6 version texts asked for. */
int tls_test_count(int which) { switch(which) { case 0: return atomic_load(&calls); case 1: return atomic_load(&reads);
 case 2: return atomic_load(&writes); case 3: return atomic_load(&shutdowns);
 case 5: return atomic_load(&contexts)-atomic_load(&freed); case 6: return atomic_load(&versions);
 default: return queued; } }
void tls_test_depth(int entries) { assert(entries>=0 && entries<=16); depth=entries; }
void tls_test_fail(const char *call) { snprintf(broken,sizeof(broken),"%s",call); }

const char *SSL_CIPHER_get_name(const void *cipher) { entered(); assert(cipher==(void *)2); return "TLS_FAKE_CUSTOM"; }
