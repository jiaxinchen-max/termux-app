"""Real GTK/Qt callback debugging using the production headless-window launcher.
Run in the same private probe directory as probe-fifo.py; no desktop or APK install.
"""
import os, subprocess, pty, time, select, sys, fcntl, termios
from pathlib import Path
root=Path(sys.argv[1]);prefix=Path(os.environ['PREFIX'])
def waitfile(path,timeout=30):
    end=time.monotonic()+timeout
    while not path.is_file() or not path.stat().st_size:
        if time.monotonic()>end: raise TimeoutError(str(path))
        time.sleep(.02)
def birth(pid):return Path('/proc/%d/stat'%pid).read_text().rsplit(')',1)[1].split()[19]
base='''static int twice(int n) {
 int result=n*2;
 return result;
}
static void clicked(void) {
 int value=7;
 int answer=twice(value);
 fprintf(stderr,"CALLBACK=%d\\n",answer);
}
'''
programs={
 'gtk': ('#include <gtk/gtk.h>\n#include <stdio.h>\n'+base+'''
static void button_clicked(GtkButton *button, gpointer data) { (void)button; (void)data; clicked(); }
static gboolean fire(gpointer button) { gtk_button_clicked(GTK_BUTTON(button)); return G_SOURCE_REMOVE; }
int main(int argc,char **argv) {
 gtk_init(&argc,&argv);GtkWidget *window=gtk_window_new(GTK_WINDOW_TOPLEVEL),*button=gtk_button_new_with_label("Debug GTK");
 gtk_container_add(GTK_CONTAINER(window),button);g_signal_connect(button,"clicked",G_CALLBACK(button_clicked),NULL);gtk_widget_show_all(window);
 g_timeout_add(1500,fire,button);gtk_main();return 0;
}
''','clang','gtk+-3.0','.c'),
 'qt': ('#include <QApplication>\n#include <QPushButton>\n#include <QTimer>\n#include <stdio.h>\n'+base+'''
int main(int argc,char **argv) {
 QApplication app(argc,argv);QPushButton button("Debug Qt");button.show();
 QObject::connect(&button,&QPushButton::clicked,[](){clicked();});
 QTimer::singleShot(1500,&button,&QPushButton::click);return app.exec();
}
''','clang++','Qt6Widgets','.cpp')}
for kind,(source,compiler,package,suffix) in programs.items():
    job=root/('graphics-'+kind+'-'+str(time.time_ns()));job.mkdir()
    code=job/('sample'+suffix);code.write_text(source);executable=job/'sample'
    flags=subprocess.check_output([str(prefix/'bin/pkg-config'),'--cflags','--libs',package],text=True).split()
    subprocess.run([str(prefix/'bin'/compiler),'-g','-O0',str(code),'-o',str(executable)]+flags,check=True)
    line=next(i for i,s in enumerate(source.splitlines(),1) if 'int answer=' in s)
    for name in ['debug.commands','debug.events']:os.mkfifo(job/name,0o600)
    for name in ['linux-run.sh','linux-window']:(job/name).symlink_to(root/name)
    launch=job/'gdb.sh';launch.write_text('#!'+str(prefix/'bin/bash')+'\nexec "$PREFIX/bin/gdb" --interpreter=mi2 --nx --nh -iex "set auto-load off" < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events" 2> "$IDE_JOB_DIR/gdb.log"\n');launch.chmod(0o700)
    client_output=(job/'client.log').open('w');controller=subprocess.Popen(['/apex/com.android.art/bin/dalvikvm64','-cp',str(root/'backend.dex'),'com.termux.ui.ide.BackendProbe',str(job),'graphics',str(executable),str(code),'graphics',str(line)],stdout=client_output,stderr=subprocess.STDOUT)
    master,slave=pty.openpty();supervisor=None;output=b''
    try:
        waitfile(job/'client.ready');env=os.environ.copy();env.update(IDE_JOB_DIR=str(job),IDE_LINUX_DISPLAY='800x600',IDE_X_SERVER='legacy')
        supervisor=subprocess.Popen([str(root/'supervisor'),str(os.getpid()),birth(os.getpid()),str(job),'--','--debug-tty',str(prefix/'bin/bash'),str(job/'linux-run.sh'),str(launch)],stdin=slave,stdout=slave,stderr=slave,env=env,preexec_fn=lambda:(os.setsid(),fcntl.ioctl(slave,termios.TIOCSCTTY,0)))
        os.close(slave);slave=-1;until=time.monotonic()+70
        while controller.poll() is None:
            if time.monotonic()>until:raise TimeoutError(kind)
            if select.select([master],[],[],.03)[0]:
                try:output+=os.read(master,8192)
                except OSError:pass
        controller.wait(3);client_output.flush();text=(job/'client.log').read_text();print(kind,text,flush=True);assert controller.returncode==0,(text,output)
        supervisor.wait(15)
        try:
            while select.select([master],[],[],.1)[0]:output+=os.read(master,8192)
        except OSError:pass
        assert b'CALLBACK=14' in output,output
        result=(job/'supervisor.result').read_text();assert 'cleanup=complete' in result,result
        assert not (prefix/'tmp/.X11-unix/X85').exists();assert not (prefix/'tmp/.X85-lock').exists()
        print('REAL_GUI_CALLBACK_'+kind.upper()+'_PASS',result.replace('\n',' '),'PTY',repr(output),flush=True)
    finally:
        (job/'supervisor.cancel').touch()
        if controller.poll() is None:controller.kill();controller.wait()
        if supervisor is not None:supervisor.wait(15)
        client_output.close()
        os.close(master)
        if slave>=0:os.close(slave)
