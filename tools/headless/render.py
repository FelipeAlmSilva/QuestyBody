import json, math, sys
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

def rz(v,d):
    a=math.radians(d); c,s=math.cos(a),math.sin(a); return (v[0]*c-v[1]*s, v[0]*s+v[1]*c, v[2])
def rx(v,d):
    a=math.radians(d); c,s=math.cos(a),math.sin(a); return (v[0], v[1]*c-v[2]*s, v[1]*s+v[2]*c)
def ry(v,d):
    a=math.radians(d); c,s=math.cos(a),math.sin(a); return (v[0]*c+v[2]*s, v[1], -v[0]*s+v[2]*c)
def rot(v,e): return ry(rx(rz(v,e[2]),e[0]),e[1])

def load(name):
    return json.load(open(f"out/{name}.json"))
def at(frames,t):
    return min(frames,key=lambda f:abs(f["t"]-t))

BONES=[(3,0),(0,4),(4,1),(0,5),(5,2)]  # chest-hip, hip-knee-foot (L,R)
def draw(ax,f,view,title,cx,cz):
    P=f["pos"]; head=f["head"]
    def pt(p):
        x,y,z=p
        if view=="front": return (x-cx, y)
        if view=="side": return (z-cz, y)
        return (x-cx, z-cz)
    def line(a,b,c="k",lw=2):
        A,B=pt(a),pt(b); ax.plot([A[0],B[0]],[A[1],B[1]],c=c,lw=lw)
    # floor
    if view!="top": ax.axhline(0,c="#888",lw=1)
    line(head,P[3],"#444"); 
    for a,b in BONES: line(P[a],P[b])
    for i,c in ((0,"#c33"),(1,"#c33")):
        pass
    names=["Q","PE","PD","P","JE","JD","CE","CD"]
    cols=["#e67e22","#2980b9","#2980b9","#8e44ad","#16a085","#16a085","#7f8c8d","#7f8c8d"]
    for i in range(8):
        x,y=pt(P[i]); ax.scatter([x],[y],s=28,c=cols[i],zorder=5)
        if i in (0,1,2,3): ax.text(x,y,names[i],fontsize=6,ha="left",va="bottom")
    hx,hy=pt(head); ax.scatter([hx],[hy],s=140,facecolors="none",edgecolors="k",lw=2,zorder=5)
    for h in (f["lh"],f["rh"]):
        if h: 
            x,y=pt(h); ax.scatter([x],[y],s=24,c="#c0392b",marker="s",zorder=5)
    # hip axes: up (green) and forward (blue)
    for idx,(vec,c) in enumerate(((  (0,1,0),"#27ae60"),((0,0,1),"#2c3e50"))):
        r=rot(vec,f["rot"][0]); x0,y0=pt(P[0]); x1,y1=pt((P[0][0]+r[0]*0.3,P[0][1]+r[1]*0.3,P[0][2]+r[2]*0.3))
        ax.annotate("",xy=(x1,y1),xytext=(x0,y0),arrowprops=dict(arrowstyle="->",color=c,lw=1.6))
    ax.set_title(title,fontsize=8)
    ax.set_aspect("equal")
    if view=="top": ax.set_xlim(-1.1,1.1); ax.set_ylim(-1.1,1.1)
    else: ax.set_xlim(-1.1,1.1); ax.set_ylim(-0.1,1.9)
    ax.tick_params(labelsize=6)

def sheet(items,out):
    fig,axs=plt.subplots(len(items),3,figsize=(9,3.1*len(items)))
    for r,(name,t,label) in enumerate(items):
        fr=load(name); f=at(fr,t)
        cx,cz=f["head"][0],f["head"][2]
        for c,v in enumerate(("front","side","top")):
            draw(axs[r][c],f,v,f"{label} t={f['t']:.2f}s pose={f['pose']} [{v}]",cx,cz)
    plt.tight_layout(); plt.savefig(out,dpi=80); plt.close()

sheet([("Em_p_parado",3,"Em pé"),("Andar_3_m_pra_frente",2.5,"Andando"),("Agachar_e_levantar",2.8,"Agachado"),("Inclinar_pra_frente_amarrar_o_sapato_",3.2,"Inclinado")],"A.png")
sheet([("Pose_sentar_cadeira_",5,"Sentar"),("Pose_pernas_cruzadas",5,"Cruzadas"),("Pose_ajoelhar",5,"Ajoelhar"),("Autom_tico_sentar_sozinho",7,"Auto sentar")],"B.png")
sheet([("Pose_deitar_de_costas",5,"Costas"),("Pose_deitar_lado_esquerdo",5,"Lado E"),("Pose_deitar_lado_direito",5,"Lado D"),("Autom_tico_deitar_sozinho",8,"Auto deitar")],"C.png")
sheet([("Chute_m_o_dir_",1.75,"Chute D"),("Pulo_girando",1.8,"Pulo girando"),("T_pose_calibra_o_",3,"T-pose"),("M_os_juntas_frente",4,"Mãos juntas")],"D.png")
