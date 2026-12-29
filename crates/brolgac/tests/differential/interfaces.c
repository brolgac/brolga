// A machine with several network interfaces, put in front of the system with `LD_PRELOAD`.
//
// It answers what OpenJDK asks on Linux (`SIOCGIFCONF`, `/proc/net/if_inet6` and the calls of
// netdevice(7)) and what the runtime asks (getifaddrs(3)) from the same tables. The IPv6
// addresses are in the table's order in the file and in the reverse order from getifaddrs(3), since
// Linux has two orders for them too.
#define _GNU_SOURCE
#include <arpa/inet.h>
#include <dlfcn.h>
#include <errno.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <net/if_arp.h>
#include <netpacket/packet.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>
struct link { const char *name; int index, flags, mtu, type; unsigned char mac[6]; };
static struct link L[] = {
 {"lo",1,IFF_UP|IFF_LOOPBACK|IFF_RUNNING,65536,772,{0}},
 {"eth0",2,IFF_UP|IFF_BROADCAST|IFF_RUNNING|IFF_MULTICAST,1500,1,{2,0,0,0,0,2}},
 {"wlan0",3,IFF_UP|IFF_BROADCAST|IFF_MULTICAST,1400,1,{2,0,0,0,0,3}},
 {"dummy0",4,IFF_BROADCAST,1500,1,{0}},
 {"tun0",5,IFF_UP|IFF_POINTOPOINT|IFF_RUNNING|IFF_NOARP,1420,65534,{0}},
 {"eth1",6,IFF_BROADCAST,9000,1,{2,0,0,0,0,6}},
 {"gre0",7,IFF_UP|IFF_POINTOPOINT|IFF_RUNNING,1476,778,{203,0,113,9,0,0}},
};
struct v4 { const char *label; int link; const char *addr, *mask, *brd; };
static struct v4 A[] = {
 {"lo",0,"127.0.0.1","255.0.0.0",NULL},
 {"eth1",5,"198.51.100.5","255.255.255.0","198.51.100.255"},
 {"eth0",1,"192.0.2.3","255.255.255.128","192.0.2.127"},
 {"eth0:1",1,"192.0.2.4","255.255.0.0","192.0.255.255"},
 {"eth0",1,"192.0.2.209","255.255.255.128",NULL},
 {"tun0",4,"203.0.113.1","255.255.255.255",NULL},
 {"gre0",6,"203.0.113.9","255.255.255.252",NULL},
};
struct v6 { int link; const char *addr; int prefix, scope; };
static struct v6 B[] = {
 {2,"fe80::3",64,0x20}, {1,"2001:db8::2",64,0}, {0,"::1",128,0x10}, {1,"fe80::2",64,0x20}, {1,"fec0::2",64,0x40},
};
#define N(a) (int)(sizeof(a)/sizeof*(a))
/* The file `gone` in the working directory takes eth0 away. */
static int gone(int link) { return link == 1 && access("gone", F_OK) == 0; }
static struct link *find(const char *name, int *li) {
  char base[IFNAMSIZ+1]={0}; strncpy(base,name,IFNAMSIZ); char *c=strchr(base,':'); if(c)*c=0;
  for (int i=0;i<N(L);i++) if(!strcmp(L[i].name,base) && !gone(i)) { if(li)*li=i; return &L[i]; }
  return NULL;
}
static void sa4(struct sockaddr *s, const char *a) { struct sockaddr_in *in=(void*)s; memset(in,0,sizeof*in); in->sin_family=AF_INET; inet_pton(AF_INET,a,&in->sin_addr); }
int ioctl(int fd, unsigned long req, ...) {
  va_list ap; va_start(ap,req); void *arg=va_arg(ap,void*); va_end(ap);
  static int (*real)(int,unsigned long,...); if(!real) real=dlsym(RTLD_NEXT,"ioctl");
  if (req==SIOCGIFCONF) {
    struct ifconf *c=arg; int n=0, cap=c->ifc_buf? c->ifc_len/(int)sizeof(struct ifreq):1000;
    for (int i=0;i<N(A);i++) { if(gone(A[i].link)) continue; if(n>=cap) break;
      if (c->ifc_buf) { struct ifreq *r=&c->ifc_req[n]; memset(r,0,sizeof*r); strcpy(r->ifr_name,A[i].label); sa4(&r->ifr_addr,A[i].addr); }
      n++; }
    c->ifc_len=n*sizeof(struct ifreq); return 0;
  }
  if (req==SIOCGIFFLAGS||req==SIOCGIFMTU||req==SIOCGIFINDEX||req==SIOCGIFHWADDR||req==SIOCGIFNETMASK||req==SIOCGIFBRDADDR||req==SIOCGIFADDR) {
    struct ifreq *r=arg; struct link *l=find(r->ifr_name,NULL); if(!l){errno=ENODEV;return -1;}
    if (req==SIOCGIFFLAGS) r->ifr_flags=l->flags;
    else if (req==SIOCGIFMTU) r->ifr_mtu=l->mtu;
    else if (req==SIOCGIFINDEX) r->ifr_ifindex=l->index;
    else if (req==SIOCGIFHWADDR) { r->ifr_hwaddr.sa_family=l->type; memcpy(r->ifr_hwaddr.sa_data,l->mac,6); }
    else { struct sockaddr_in *q=(void*)&r->ifr_addr; struct v4 *hit=NULL;
      for (int i=0;i<N(A);i++) if(!strcmp(A[i].label,r->ifr_name)) { struct in_addr x; inet_pton(AF_INET,A[i].addr,&x); if(!hit)hit=&A[i]; if(q->sin_family==AF_INET && q->sin_addr.s_addr==x.s_addr){hit=&A[i];break;} }
      if(!hit){errno=EADDRNOTAVAIL;return -1;}
      sa4(&r->ifr_addr, req==SIOCGIFNETMASK?hit->mask: req==SIOCGIFADDR?hit->addr: hit->brd?hit->brd:"0.0.0.0"); }
    return 0;
  }
  return real(fd,req,arg);
}
static FILE *inet6(void) {
  FILE *f=tmpfile();
  for (int i=0;i<N(B);i++) { if(gone(B[i].link)) continue; unsigned char b[16]; inet_pton(AF_INET6,B[i].addr,b); for(int k=0;k<16;k++)fprintf(f,"%02x",b[k]); fprintf(f," %02x %02x %02x 80 %8s\n",L[B[i].link].index,B[i].prefix,B[i].scope,L[B[i].link].name); }
  rewind(f); return f;
}
#define FOPEN(fn) FILE *fn(const char *p, const char *m) { static FILE *(*real)(const char*,const char*); if(!real) real=dlsym(RTLD_NEXT,#fn); if(!strcmp(p,"/proc/net/if_inet6")) return inet6(); return real(p,m); }
FOPEN(fopen) FOPEN(fopen64)
unsigned int if_nametoindex(const char *n) { struct link *l=find(n,NULL); if(!l){errno=ENODEV;return 0;} return l->index; }
/* getifaddrs: the links, then the IPv4 addresses, then the IPv6 addresses. */
static struct ifaddrs *node(struct ifaddrs ***tail, const char *name, int flags) { struct ifaddrs *n=calloc(1,sizeof*n); n->ifa_name=strdup(name); n->ifa_flags=flags; **tail=n; *tail=&n->ifa_next; return n; }
static struct sockaddr *new4(const char *a){struct sockaddr*s=calloc(1,sizeof(struct sockaddr_in));sa4(s,a);return s;}
static struct sockaddr *new6(const unsigned char *a,int scope){struct sockaddr_in6*s=calloc(1,sizeof*s);s->sin6_family=AF_INET6;memcpy(&s->sin6_addr,a,16);s->sin6_scope_id=scope;return (void*)s;}
int getifaddrs(struct ifaddrs **out) {
  struct ifaddrs **tail=out; *out=NULL;
  for (int i=0;i<N(L);i++) { if(gone(i))continue; struct ifaddrs *n=node(&tail,L[i].name,L[i].flags); if(L[i].type==65534) continue; /* glibc gives no address for a link without a hardware address */ struct sockaddr_ll *s=calloc(1,sizeof*s); s->sll_family=AF_PACKET; s->sll_ifindex=L[i].index; s->sll_hatype=L[i].type; s->sll_halen=L[i].type==778?4:6; memcpy(s->sll_addr,L[i].mac,s->sll_halen); n->ifa_addr=(void*)s; }
  for (int i=0;i<N(A);i++) { int k=A[i].link; if(gone(k))continue; struct ifaddrs *n=node(&tail,A[i].label,L[k].flags); n->ifa_addr=new4(A[i].addr); n->ifa_netmask=new4(A[i].mask); if(A[i].brd) n->ifa_broadaddr=new4(A[i].brd); else if(L[k].flags&(IFF_POINTOPOINT|IFF_LOOPBACK)) n->ifa_dstaddr=new4(A[i].addr); }
  for (int i=N(B)-1;i>=0;i--) { int k=B[i].link; if(gone(k))continue; struct ifaddrs *n=node(&tail,L[k].name,L[k].flags); unsigned char a[16],m[16]={0}; inet_pton(AF_INET6,B[i].addr,a); for(int b=0;b<B[i].prefix;b++)m[b/8]|=0x80>>(b%8); n->ifa_addr=new6(a,B[i].scope==0x20?L[k].index:0); n->ifa_netmask=new6(m,0); }
  return 0;
}
void freeifaddrs(struct ifaddrs *p) { while(p){struct ifaddrs*n=p->ifa_next; free(p->ifa_name); free(p->ifa_addr); free(p->ifa_netmask); free(p->ifa_broadaddr); free(p); p=n;} }
