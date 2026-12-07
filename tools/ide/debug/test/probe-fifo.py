"""Run on Termux after compiling BackendProbe with the current host backend sources."""
import os,subprocess,pty,time,select,re,sys,json,fcntl,termios
from pathlib import Path
root=Path(sys.argv[1]);os.chdir(root)
env=os.environ.copy();env['JAVA_HOME']=str(Path(env['PREFIX'])/'lib/jvm/java-17-openjdk')
base=root/'fifo';base.mkdir(exist_ok=True)
def stat(pid):return Path('/proc/%d/stat'%pid).read_text().rsplit(')',1)[1].split()[19]
def waitfile(path,timeout=25):
 until=time.time()+timeout
 while not path.is_file():
  if time.time()>until:raise TimeoutError(str(path))
  time.sleep(.02)
def one(kind,index,stop=False):
 job=base/('%s-%d-%d'%(kind,index,time.time_ns()));job.mkdir();os.mkfifo(job/'debug.events',0o600);os.mkfifo(job/'debug.commands',0o600)
 master,slave=pty.openpty();cmd=['/apex/com.android.art/bin/dalvikvm64','-cp',str(root/'backend.dex'),'com.termux.ui.ide.BackendProbe',str(job),kind,str(root/'debug-sample'),str(root/'debug-sample.c')]
 if stop:cmd+=['stop']
 elif len(sys.argv)>3 and sys.argv[3]=='ctrlc' and kind=='native':cmd+=['ctrlc']
 client_output=(job/"client.log").open("w");controller=subprocess.Popen(cmd,stdout=client_output,stderr=subprocess.STDOUT,env=env);sup=None
 try:
  waitfile(job/'client.ready')
  script='''#!/data/data/com.termux/files/usr/bin/bash
set -eu
if [ "$IDE_DEBUG_KIND" = java ]; then tty > "$IDE_JOB_DIR/debug.tty"; fi
if [ "$IDE_DEBUG_KIND" = java ]; then
 "$JAVA_HOME/bin/java" --add-modules jdk.jdi -jar "$IDE_DEBUG_HELPER" < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events" 2> "$IDE_JOB_DIR/helper.log" &
 export JAVA_OPTS='-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:0'
 "$JAVA_HOME/bin/java" $JAVA_OPTS -cp "$IDE_DEBUG_ROOT" DebugSample
else
 exec "$PREFIX/bin/gdb" --interpreter=mi2 --nx --nh -iex 'set auto-load off' < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events" 2> "$IDE_JOB_DIR/helper.log"
fi
'''
  (job/'run.sh').write_text(script)
  local=env.copy();local.update(IDE_JOB_DIR=str(job),IDE_DEBUG_KIND=kind,IDE_DEBUG_HELPER=str(root/'debug-agent.jar'),IDE_DEBUG_ROOT=str(root))
  sup=subprocess.Popen([str(root/'supervisor'),str(os.getpid()),stat(os.getpid()),str(job),'--']+(['--debug-tty'] if kind=='native' else [])+[env['PREFIX']+'/bin/bash',str(job/'run.sh')],stdin=slave,stdout=slave,stderr=slave,env=local,preexec_fn=lambda:(os.setsid(),fcntl.ioctl(slave,termios.TIOCSCTTY,0)))
  os.close(slave);slave=-1;output=b'';sent=False;interrupted=False;until=time.time()+55
  while controller.poll() is None:
   if time.time()>until:raise TimeoutError('controller')
   if select.select([master],[],[],.03)[0]:
    try:data=os.read(master,8192)
    except OSError:data=b''
    output+=data
    if kind=='java' and not (job/'port').is_file():
     match=re.search(rb'address: (\d+)',output)
     if match:(job/'port').write_text(match[1].decode())
   if (job/'interrupt.ready').is_file() and not interrupted:os.write(master,b'\x03');interrupted=True
   if (job/'input.ready').is_file() and not sent:os.write(master,b'hello\n');sent=True
  controller.wait(3);client_output.flush();text=(job/"client.log").read_text();print(text,flush=True)
  print("PTY_BEFORE_EXIT",repr(output),flush=True);assert controller.returncode==0,(controller.returncode,text)
  assert sup.wait(12)==0 or stop
  result=(job/'supervisor.result').read_text();assert 'cleanup=complete' in result,result
  if not stop:
   try:
    while select.select([master],[],[],.1)[0]:output+=os.read(master,8192)
   except OSError:pass
   assert b'14:hello' in output,output
  print('SUPERVISOR_CLEANUP',index,kind,result.replace('\n',' '),'PTY',output.decode(errors='replace'),flush=True)
 finally:
  (job/'supervisor.cancel').touch()
  if controller.poll() is None:controller.kill();controller.wait(3);client_output.flush();print((job/"client.log").read_text(),flush=True)
  if sup is not None:
   try:sup.wait(12)
   except subprocess.TimeoutExpired:sup.kill();sup.wait();raise
  client_output.close()
  os.close(master)
  if slave>=0:os.close(slave)
for i in range(int(sys.argv[2]) if len(sys.argv)>2 else 1):
 for kind in ['native','java']:one(kind,i,stop=i%2==1)
print('REAL_ART_FIFO_SUPERVISOR_PASS',flush=True)
