"""Panel Windows para iniciar/detener Nexo Contable Pro Server."""
import threading, socket, webbrowser, io, time, json
import customtkinter as ctk
import uvicorn
from PIL import Image
import qrcode
from app.api import app
from app.config import HOST, PORT, data_root

ctk.set_appearance_mode('dark'); ctk.set_default_color_theme('blue')
class ServerPanel(ctk.CTk):
    def __init__(self):
        super().__init__(); self.title('Nexo Contable Pro Server'); self.geometry('920x650'); self.minsize(760,560)
        self.server=None; self.thread=None; self.port=PORT
        self.config_path=data_root()/'server_config.json'
        try: self.saved=json.loads(self.config_path.read_text('utf-8'))
        except Exception: self.saved={}
        self.host=self.saved.get('host','127.0.0.1')
        self.grid_columnconfigure(0,weight=1); self.grid_rowconfigure(1,weight=1)
        head=ctk.CTkFrame(self); head.grid(row=0,column=0,sticky='ew',padx=14,pady=14); head.grid_columnconfigure(1,weight=1)
        ctk.CTkLabel(head,text='NEXO CONTABLE PRO',font=('Segoe UI',22,'bold')).grid(row=0,column=0,padx=18,pady=14)
        self.status=ctk.CTkLabel(head,text='● Detenido',text_color='#f59e0b'); self.status.grid(row=0,column=1,sticky='w')
        self.start_btn=ctk.CTkButton(head,text='Iniciar servidor',command=self.toggle); self.start_btn.grid(row=0,column=2,padx=12)
        body=ctk.CTkFrame(self,fg_color='transparent'); body.grid(row=1,column=0,sticky='nsew',padx=14,pady=(0,14)); body.grid_columnconfigure(0,weight=1); body.grid_columnconfigure(1,weight=1); body.grid_rowconfigure(0,weight=1)
        left=ctk.CTkFrame(body); left.grid(row=0,column=0,sticky='nsew',padx=(0,7)); left.grid_columnconfigure(0,weight=1)
        ctk.CTkLabel(left,text='Conexión',font=('Segoe UI',16,'bold')).grid(row=0,column=0,padx=16,pady=14,sticky='w')
        self.network=ctk.CTkSwitch(left,text='Permitir conexiones de la red local',command=self.change_network); self.network.grid(row=1,column=0,padx=16,pady=8,sticky='w')
        if self.host=='0.0.0.0': self.network.select()
        self.local=ctk.CTkEntry(left); self.local.grid(row=2,column=0,padx=16,pady=5,sticky='ew'); self.local.insert(0,f'http://127.0.0.1:{self.port}')
        self.lan=ctk.CTkEntry(left); self.lan.grid(row=3,column=0,padx=16,pady=5,sticky='ew'); self.lan.insert(0,f'http://{self.get_ip()}:{self.port}')
        ctk.CTkButton(left,text='Abrir documentación API',command=lambda:webbrowser.open(f'http://127.0.0.1:{self.port}/docs')).grid(row=4,column=0,padx=16,pady=10,sticky='ew')
        ctk.CTkButton(left,text='Abrir carpeta de datos',command=lambda:__import__('os').startfile(str(data_root()))).grid(row=5,column=0,padx=16,pady=5,sticky='ew')
        ctk.CTkLabel(left,text='La APK inicia sesión con usuario y contraseña.\nEl QR solo facilita configurar la dirección del servidor.',text_color='gray',wraplength=340).grid(row=6,column=0,padx=16,pady=16)
        right=ctk.CTkFrame(body); right.grid(row=0,column=1,sticky='nsew',padx=(7,0)); right.grid_columnconfigure(0,weight=1)
        ctk.CTkLabel(right,text='Conectar dispositivo',font=('Segoe UI',16,'bold')).grid(row=0,column=0,pady=14)
        self.qr_label=ctk.CTkLabel(right,text='Inicia el servidor para generar el QR'); self.qr_label.grid(row=1,column=0,padx=20,pady=10)
        self.log=ctk.CTkTextbox(right); self.log.grid(row=2,column=0,sticky='nsew',padx=14,pady=14); right.grid_rowconfigure(2,weight=1)
        self.protocol('WM_DELETE_WINDOW',self.on_close)
    def get_ip(self):
        try:
            s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(('10.255.255.255',1)); ip=s.getsockname()[0]; s.close(); return ip
        except OSError:return '127.0.0.1'
    def write(self,msg): self.log.insert('end',msg+'\n'); self.log.see('end')
    def change_network(self):
        was=bool(self.server and self.server.started)
        if was:self.stop()
        self.host='0.0.0.0' if self.network.get() else '127.0.0.1'
        self.config_path.write_text(json.dumps({'host':self.host,'port':self.port},indent=2),encoding='utf-8')
        if was:self.after(1000,self.start)
        self.lan.configure(state='normal' if self.network.get() else 'disabled')
    def start(self):
        if self.server and self.server.started:return
        config=uvicorn.Config(app,host=self.host,port=self.port,log_level='info',access_log=True)
        self.server=uvicorn.Server(config)
        self.thread=threading.Thread(target=self.server.run,daemon=True); self.thread.start()
        self.status.configure(text='● Iniciando…',text_color='#f59e0b'); self.start_btn.configure(text='Detener servidor')
        self.after(1200,self.refresh)
    def stop(self):
        if self.server:self.server.should_exit=True
        self.status.configure(text='● Deteniendo',text_color='#f59e0b'); self.start_btn.configure(text='Iniciar servidor')
        self.qr_label.configure(image=None,text='Servidor detenido')
    def toggle(self):
        if self.server and self.thread and self.thread.is_alive():self.stop()
        else:self.start()
    def refresh(self):
        if not self.server or not self.thread or not self.thread.is_alive():return
        import urllib.request
        try:
            urllib.request.urlopen(f'http://127.0.0.1:{self.port}/health',timeout=2).read()
            self.status.configure(text='● Servidor activo',text_color='#22c55e')
            if self.host!='0.0.0.0':
                self.qr_label.configure(image=None,text='Activa las conexiones de red local para mostrar el QR')
            else:
                url=f'http://{self.get_ip()}:{self.port}/connect'
                qr=qrcode.make(url); qr=qr.resize((260,260)); self.qr_image=ctk.CTkImage(light_image=qr,dark_image=qr,size=(260,260))
                self.qr_label.configure(image=self.qr_image,text='')
        except Exception as e:self.status.configure(text='● Esperando API',text_color='#f59e0b')
        self.after(4000,self.refresh)
    def on_close(self):
        self.stop(); self.destroy()
if __name__=='__main__':ServerPanel().mainloop()
