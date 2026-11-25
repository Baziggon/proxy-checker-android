import re

RUTA = 'app/src/main/res/layout/actividad_principal.xml'
TAG = re.compile(r'<(/?)([A-Za-z0-9_.:]*)((?:[^>"\']|"[^"]*"|\'[^\']*\')*)>')
VACIAS = {'View', 'com.ejemplo.app.VistaGrafico'}


def revisar(texto, contexto_lineas=6):
    pila = []
    linea = 1
    pos = 0
    for m in TAG.finditer(texto):
        linea += texto.count('\n', pos, m.start())
        pos = m.start()
        cierre, nombre, atributos = m.group(1), m.group(2), m.group(3)
        if not nombre:
            continue
        if cierre:
            if not pila:
                print('ERROR linea', linea, 'cierra', nombre, 'sin nada abierto')
            elif pila[-1][0] != nombre:
                print('ERROR linea', linea, 'cierra', nombre, 'pero esta abierto', pila[-1])
                pila.pop()
            else:
                pila.pop()
        elif not atributos.rstrip().endswith('/') and nombre not in VACIAS:
            pila.append((nombre, linea))
    lineas = texto.split('\n')
    for nombre, ln in pila:
        print('SIN CERRAR', nombre, 'abierto en', ln, '->', repr(lineas[ln - 1].strip()[:60]),
              '| contexto:', [l.strip()[:40] for l in lineas[max(0, ln - 2):ln + contexto_lineas]])
    return pila


if __name__ == '__main__':
    texto = open(RUTA, encoding='utf-8').read()
    pila = revisar(texto)
    print('stack final:', pila)
