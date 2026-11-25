RUTA = 'app/src/main/res/layout/actividad_principal.xml'
L = open(RUTA, encoding='utf-8').read().split('\n')

# Наводим порядок в шапке: закрываем шапку (строку 8) сразу после кнопки «Запуск»,
# перед комментарием про вкладки, и убираем лишний закрывающий тег.

assert L[8].strip() == '<LinearLayout', L[8]
assert L[60].strip() == 'android:textColor="@color/blanco" />', L[60]
assert L[61].strip().startswith('<!--'), L[61]
assert L[62].strip() == '</LinearLayout>', L[62]

cierre = L[62]
del L[62]
L[61:61] = ['    </LinearLayout>', '']
# теперь: 61 = закрытие шапки, 62 = пустая, 63 = комментарий, 64 = LinearLayout вкладок

open(RUTA, 'w', encoding='utf-8').write('\n'.join(L))
print('lineas', len(L))
