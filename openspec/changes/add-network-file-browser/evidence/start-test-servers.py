import os,pathlib,subprocess,json,shutil,sys,time
p=pathlib.Path('/tmp/network-browser-protocols');p.mkdir(exist_ok=True);p.chmod(0o755)
for name in ('data','smb-private','smb-lock','smb-state','smb-cache','logs'):(p/name).mkdir(exist_ok=True)
(p/'data').chmod(0o777)
for n in ('空目录','中文 空格'):(p/'data'/n).mkdir(exist_ok=True);(p/'data'/n).chmod(0o777)
(p/'data'/'源文件.txt').write_text('文件浏览器测试\n');(p/'data'/'源文件.txt').chmod(0o666)
try:(p/'data'/'不跟随链接').symlink_to('/etc')
except FileExistsError:pass
user='netbrowser_test';password='NetworkBrowser-LocalTest-Only'
def run(args,**kw):return subprocess.run(args,check=True,**kw)
if subprocess.run(['id',user],capture_output=True).returncode!=0:run(['sudo','-n','useradd','-M','-s','/bin/sh',user])
run(['sudo','-n','chpasswd'],input=f'{user}:{password}\n',text=True)
if not (p/'host_key').exists():run(['ssh-keygen','-q','-t','ed25519','-N','','-f',str(p/'host_key')])
if not (p/'id_key').exists():run(['ssh-keygen','-q','-t','ed25519','-N','test-passphrase','-f',str(p/'id_key')])
(p/'sshd_config').write_text(f'''Port 12222
ListenAddress 127.0.0.1
HostKey {p}/host_key
PidFile {p}/sshd.pid
AuthorizedKeysFile {p}/id_key.pub
StrictModes no
PasswordAuthentication yes
PubkeyAuthentication yes
KbdInteractiveAuthentication no
UsePAM no
AllowUsers {user}
Subsystem sftp internal-sftp
LogLevel ERROR
''')
run(['sudo','-n','mkdir','-p','/run/sshd'])
conf=f'''[global]
workgroup = WORKGROUP
server role = standalone server
interfaces = 127.0.0.1
bind interfaces only = yes
smb ports = 1445
server min protocol = SMB2_02
server max protocol = SMB3
server signing = mandatory
passdb backend = tdbsam:{p}/smb-private/passdb.tdb
private dir = {p}/smb-private
lock directory = {p}/smb-lock
state directory = {p}/smb-state
cache directory = {p}/smb-cache
pid directory = {p}
log file = {p}/logs/smb.log
load printers = no
printing = bsd
printcap name = /dev/null
[files]
path = {p}/data
read only = no
valid users = {user}
force user = user
follow symlinks = no
wide links = no
[readonly]
path = {p}/data
read only = yes
valid users = {user}
force user = user
'''
(p/'smb.conf').write_text(conf)
run(['sudo','-n','smbpasswd','-s','-a',user,'-c',str(p/'smb.conf')],input=password+'\n'+password+'\n',text=True,stdout=subprocess.DEVNULL)
ftp='''from pyftpdlib.authorizers import DummyAuthorizer
from pyftpdlib.handlers import FTPHandler
from pyftpdlib.servers import FTPServer
import sys
root=sys.argv[1]
a=DummyAuthorizer();a.add_user("netbrowser_test","NetworkBrowser-LocalTest-Only",root,perm="elradfmwMT");a.add_anonymous(root)
FTPHandler.authorizer=a
FTPServer(("127.0.0.1",12121),FTPHandler).serve_forever()
'''
(p/'ftp.py').write_text(ftp)
processes=[]
for name,args in [('ssh',['sudo','-n','/usr/sbin/sshd','-D','-e','-f',str(p/'sshd_config')]),('smb',['sudo','-n','/usr/sbin/smbd','-F','--no-process-group','-s',str(p/'smb.conf')]),('ftp',['/tmp/network-browser-venv/bin/python',str(p/'ftp.py'),str(p/'data')])]:
 proc=subprocess.Popen(args,stdout=(p/'logs'/f'{name}.log').open('w'),stderr=subprocess.STDOUT,start_new_session=True);processes.append({'name':name,'pid':proc.pid})
(p/'processes.json').write_text(json.dumps(processes));print(json.dumps({'root':str(p),'processes':processes}))
