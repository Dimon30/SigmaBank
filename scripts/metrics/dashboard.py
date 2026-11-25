"""Generate provisioned Grafana dashboard; no external plugins."""
import json
from pathlib import Path
from assessment import assessment_cte
from objects import objects_cte

panels = []


def panel(title, kind, x, y, w, h, targets=None, **kwargs):
    item = dict(id=len(panels)+1, title=title, type=kind, gridPos=dict(x=x,y=y,w=w,h=h),
                targets=targets or [], **kwargs)
    panels.append(item)
    return item


def prom(title, exprs, x, y, w=12, unit='short', description=''):
    panel(title, 'timeseries', x,y,w,8, [dict(refId=chr(65+i),expr=expr,legendFormat=legend,
          datasource=dict(type='prometheus',uid='runtime')) for i,(expr,legend) in enumerate(exprs)],
          datasource=dict(type='prometheus',uid='runtime'), description=description,
          fieldConfig=dict(defaults=dict(unit=unit),overrides=[]),options=dict(legend=dict(displayMode='table',placement='bottom')))


def table(title, query, y, h=10, description=''):
    return panel(title,'table',0,y,24,h,[dict(refId='A',rawSql=query,format='table',
          datasource=dict(type='postgres',uid='history'))],datasource=dict(type='postgres',uid='history'),
          description=description, options=dict(showHeader=True,cellHeight='sm'),
          fieldConfig=dict(defaults=dict(custom=dict(filterable=True)),overrides=[]))


panel('SigmaBank — измерения и сравнение версий', 'text', 0,0,16,4, options=dict(mode='markdown',content='''Живые графики — **основной стенд**. Сравнение ниже — выбранные коммиты и условия контрольных прогонов.

Пустое значение означает отсутствие измерения. Ухудшения не блокируют деплой. LCOM4 и Instability оцениваются в контексте компонента.'''))
panel('Сейчас запущена — API', 'stat',16,0,8,4,
      [dict(refId='A',expr='application_build{job="api"} and on(instance) (up{job="api"} == 1)',
            instant=True,legendFormat='{{commit}}',datasource=dict(type='prometheus',uid='runtime'))],
      datasource=dict(type='prometheus',uid='runtime'),options=dict(textMode='name',colorMode='none',graphMode='none'))
prom('API — p50 / p95 / p99',[(f'histogram_quantile({q}, sum by(le) (rate(http_server_requests_seconds_bucket{{uri!~".*events.*|/actuator/.*|/api/v1/telemetry/.*"}}[$__rate_interval])))',name) for q,name in [(0.5,'p50'),(0.95,'p95'),(0.99,'p99')]],0,4,unit='s')
prom('API — запросы/с и ответы 4xx / 5xx',[
    ('sum(rate(http_server_requests_seconds_count{uri!~"/actuator/.*|/api/v1/telemetry/.*"}[$__rate_interval]))','все / с'),
    ('sum(rate(http_server_requests_seconds_count{status=~"4.."}[$__rate_interval])) or (sum(rate(http_server_requests_seconds_count[$__rate_interval]))*0)','4xx / с'),
    ('sum(rate(http_server_requests_seconds_count{status=~"5.."}[$__rate_interval])) or (sum(rate(http_server_requests_seconds_count[$__rate_interval]))*0)','5xx / с')],12,4)
prom('API — ответы по кодам и маршрутам', [('sum by(status,uri) (rate(http_server_requests_seconds_count{uri!~"/actuator/.*|/api/v1/telemetry/.*"}[$__rate_interval]))','{{status}} {{uri}}')],0,12)
prom('Конвейер — p95 выполнения этапов', [('histogram_quantile(0.95, sum by(le,component) (rate(conveyor_stage_seconds_bucket[$__rate_interval])))','{{component}}')],12,12,unit='s')
prom('Очередь — ожидают / готовы / выполняются / сбои',[(f'conveyor_queue_{name}','{}'.format(label)) for name,label in [('pending','ожидают'),('ready','готовы'),('running','в работе'),('failed','сбои')]],0,20)
prom('Очередь и ручное ожидание — возраст старейшей задачи',[(f'conveyor_queue_{name}_seconds',label) for name,label in [('oldest_ready','готовая задача'),('manual_wait','аналитик'),('info_wait','ответ клиента')]],12,20,unit='s')
prom('Конвейер — очередь, паузы, повторы и полный путь p95',[(f'histogram_quantile(0.95,sum by(le,component)(rate({name}_seconds_bucket[$__rate_interval])))',label+' {{component}}') for name,label in [('conveyor_queue_wait','очередь'),('conveyor_scheduled_delay','пауза'),('conveyor_retry_delay','повтор'),('conveyor_application_total','полное время'),('conveyor_automatic_cycle','автоматический цикл')]],0,28,unit='s')
prom('Интеграции — p95 по источникам и результатам', [('histogram_quantile(0.95,sum by(le,component,result)(rate(integration_source_seconds_bucket[$__rate_interval])))','{{component}} {{result}}')],12,28,unit='s')
prom('JVM — память и GC', [('sum(jvm_memory_used_bytes{area="heap"})','heap, байт'),('rate(jvm_gc_pause_seconds_sum[$__rate_interval])','GC, с/с')],0,36)
prom('CPU и пул соединений', [('process_cpu_usage','CPU процесса'),('hikaricp_connections_active','соединений занято'),('hikaricp_connections_pending','ожидают соединение')],12,36)
prom('Фронтенды — LCP / INP p75 (мс)', [('histogram_quantile(0.75,sum by(le,app,vital)(rate(browser_vital_bucket{vital=~"LCP|INP"}[$__rate_interval])))','{{app}} {{vital}}')],0,44,unit='ms')
prom('Фронтенды — CLS p75 и ошибки/с', [('histogram_quantile(0.75,sum by(le,app)(rate(browser_vital_bucket{vital="CLS"}[$__rate_interval])))','{{app}} CLS'),('sum by(app)(rate(browser_errors_total[$__rate_interval]))','{{app}} ошибок/с')],12,44)
table('История развёртываний (включая завершённые тестовые)', "SELECT environment AS окружение, commit_id AS коммит, deployed_at AS развёрнута FROM deployments ORDER BY deployed_at DESC LIMIT 10",52,6)

compare = """
WITH current_run AS (
 SELECT * FROM runs WHERE commit_id=${version:sqlstring} AND kind=${kind:sqlstring}
 AND environment=${environment:sqlstring} ORDER BY captured_at DESC LIMIT 1
), baseline_run AS (
 SELECT b.* FROM runs b, current_run c WHERE b.kind=c.kind AND b.environment=c.environment
 AND b.commit_id<>c.commit_id
 AND ((${baseline:sqlstring}='__previous__' AND b.captured_at<c.captured_at
       AND b.fingerprint=c.fingerprint AND b.methodology=c.methodology AND b.status='ok')
      OR b.commit_id=${baseline:sqlstring})
 ORDER BY b.captured_at DESC LIMIT 1
), comparison AS (
 SELECT coalesce(a.component,b.component) AS component,coalesce(a.entity,b.entity) AS entity,
        coalesce(a.metric,b.metric) AS metric,coalesce(a.unit,b.unit) AS unit,
        a.value AS current_value,b.value AS baseline_value,
        (r.fingerprint=s.fingerprint AND r.methodology=s.methodology AND r.status='ok' AND s.status='ok') AS comparable,
        r.status AS current_status,s.status AS baseline_status
 FROM (SELECT * FROM measurements WHERE run_id=(SELECT id FROM current_run)) a
 FULL JOIN (SELECT * FROM measurements WHERE run_id=(SELECT id FROM baseline_run)) b
 ON (b.component,b.entity,b.metric)=(a.component,a.entity,a.metric)
 CROSS JOIN current_run r
 LEFT JOIN baseline_run s ON true
)
SELECT component AS часть,entity AS элемент,metric AS метрика,unit AS единица,current_value AS текущая,
 CASE WHEN comparable THEN baseline_value END AS базовая,
 CASE WHEN comparable THEN current_value-baseline_value END AS разница,
 CASE WHEN comparable AND baseline_value<>0 THEN round(((current_value-baseline_value)/abs(baseline_value)*100)::numeric,2) END AS "изменение, %",
 CASE WHEN NOT coalesce(comparable,false) THEN 'Нет сопоставимой базы'
      WHEN current_value IS NULL THEN 'Нет в текущем снимке'
      WHEN baseline_value IS NULL THEN 'Новое измерение'
      WHEN current_status<>'ok' OR baseline_status<>'ok' THEN 'Условия совпадают; прогон неполный/с ошибкой'
      ELSE 'Сопоставимо' END AS сравнение
FROM comparison ORDER BY component,metric,entity
"""
table('Сравнение версий — все метрики',compare,58,16,'Показатели в процентах: абсолютная разница — процентные пункты. Для остальных относительная разница — %. Рост Instability не окрашивается как ошибка. Разные условия/методики не сравниваются.')
table('Условия и полнота измерений',compare.split('), comparison AS (')[0]+"""
)
SELECT 'Текущая' AS роль,commit_id AS коммит,kind,environment,status,captured_at AS время,methodology,conditions::text FROM current_run
UNION ALL
SELECT 'База',commit_id,kind,environment,status,captured_at,methodology,conditions::text FROM baseline_run
""",74,9)
table('Граф зависимостей — рёбра выбранного анализа',"""
SELECT e->>'from' AS источник,e->>'to' AS зависимость FROM details d JOIN runs r ON r.id=d.run_id,
LATERAL jsonb_each(d.payload) p,
LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(p.value->'edges')='array' THEN p.value->'edges' ELSE '[]'::jsonb END) e
WHERE r.id=(SELECT id FROM runs WHERE commit_id=${version:sqlstring} AND kind='code'
AND environment=${environment:sqlstring} ORDER BY captured_at DESC LIMIT 1)
ORDER BY источник,зависимость
""",83,10)
table('Циклы и нарушения архитектуры',"""
SELECT p.key AS анализатор,p.value->'cycles' AS циклы,p.value->'violations' AS нарушения
FROM details d JOIN runs r ON r.id=d.run_id,LATERAL jsonb_each(d.payload) p
WHERE r.id=(SELECT id FROM runs WHERE commit_id=${version:sqlstring} AND kind='code'
AND environment=${environment:sqlstring} ORDER BY captured_at DESC LIMIT 1) AND jsonb_typeof(p.value)='object'
""",93,8)
table('История измерений по версиям',"""
SELECT r.captured_at AS время,r.commit_id AS коммит,r.kind,r.environment,r.status,m.component,m.entity,m.metric,m.value,m.unit
FROM runs r JOIN measurements m ON r.id=m.run_id
WHERE r.kind=${kind:sqlstring} AND r.environment=${environment:sqlstring}
AND m.metric IN ('cycles','architecture.violations','coverage.line','coverage.branch','p(95)','bundle.js.bytes')
ORDER BY r.captured_at DESC LIMIT 500
""",101,12)

panel('История скорости контрольного сценария', 'timeseries',0,113,12,8,
      [dict(refId='A',format='time_series',rawSql="""SELECT r.captured_at AS time,m.value AS value,m.metric AS metric
      FROM runs r JOIN measurements m ON m.run_id=r.id WHERE r.kind='performance'
      AND r.environment=${environment:sqlstring} AND m.entity='application_total_ms' AND m.metric IN ('p(50)','p(95)','p(99)')
      ORDER BY time""",datasource=dict(type='postgres',uid='history'))],
      datasource=dict(type='postgres',uid='history'),fieldConfig=dict(defaults=dict(unit='ms'),overrides=[]))
panel('История покрытия и архитектурных циклов', 'timeseries',12,113,12,8,
      [dict(refId='A',format='time_series',rawSql="""SELECT r.captured_at AS time,m.value AS value,
      m.component||':'||m.metric AS metric FROM runs r JOIN measurements m ON m.run_id=r.id
      WHERE r.kind='code' AND r.environment=${environment:sqlstring}
      AND m.metric IN ('coverage.line','coverage.branch','cycles') ORDER BY time""",datasource=dict(type='postgres',uid='history'))],
      datasource=dict(type='postgres',uid='history'))

panel('Зависимости между частями проекта', 'nodeGraph',0,121,24,16,
      [dict(refId='A',format='table',rawSql="""
      WITH edges AS (
      SELECT DISTINCT split_part(split_part(e->>'from',':',1),'/',1) AS source,
      split_part(split_part(e->>'to',':',1),'/',1) AS target
      FROM details d JOIN runs r ON r.id=d.run_id,LATERAL jsonb_each(d.payload) p,
      LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(p.value->'edges')='array' THEN p.value->'edges' ELSE '[]'::jsonb END) e
      WHERE r.id=(SELECT id FROM runs WHERE commit_id=${version:sqlstring} AND kind='code'
      AND environment=${environment:sqlstring} ORDER BY captured_at DESC LIMIT 1))
      SELECT md5(source||'->'||target) AS id,source,target FROM edges WHERE source<>target
      """,datasource=dict(type='postgres',uid='history'))],datasource=dict(type='postgres',uid='history'),
      options=dict(nodes=dict(mainStatUnit='short')))


def variable(name, query, label, current=None):
    return dict(name=name,label=label,type='query',datasource=dict(type='postgres',uid='history'),query=query,
                refresh=1,sort=0,includeAll=False,multi=False,options=[],current=current or {})


dashboard = dict(uid='sigma-project',title='SigmaBank — метрики проекта',schemaVersion=39,version=1,editable=False,
    refresh='10s',timezone='browser',time=dict(**{'from':'now-30m','to':'now'}),panels=panels,
    templating=dict(list=[
        variable('environment','SELECT DISTINCT environment AS __text,environment AS __value FROM runs ORDER BY 1','Окружение'),
        variable('kind',"SELECT DISTINCT kind AS __text,kind AS __value FROM runs WHERE environment=${environment:sqlstring} ORDER BY 1",'Тип измерений'),
        variable('version',"SELECT left(commit_id,12)||CASE WHEN commit_id LIKE '%dirty%' THEN ' dirty:'||right(commit_id,12) ELSE '' END AS __text,commit_id AS __value FROM runs WHERE kind=${kind:sqlstring} AND environment=${environment:sqlstring} GROUP BY commit_id ORDER BY max(captured_at) DESC",'Версия'),
        variable('baseline',"SELECT 'Предыдущая измеренная' AS __text,'__previous__' AS __value UNION ALL SELECT left(commit_id,12)||CASE WHEN commit_id LIKE '%dirty%' THEN ' dirty:'||right(commit_id,12) ELSE '' END,commit_id FROM runs WHERE kind=${kind:sqlstring} AND environment=${environment:sqlstring} AND commit_id<>${version:sqlstring} GROUP BY commit_id",'База',dict(text='Предыдущая измеренная',value='__previous__')),
        dict(name='focus',type='textbox',hide=2,current=dict(text='',value=''),options=[]),
    ]),annotations=dict(list=[dict(name='Развёртывания',datasource=dict(type='postgres',uid='history'),enable=True,
        rawQuery=True,rawSql='SELECT deployed_at AS time, left(commit_id,12) AS text, environment AS tags FROM deployments WHERE $__timeFilter(deployed_at)')]))

for item in panels:
    if item['title']=='JVM — память и GC':
        item['fieldConfig']['defaults']['unit']='bytes'
        item['fieldConfig']['overrides']=[dict(matcher=dict(id='byName',options='GC, с/с'),properties=[dict(id='unit',value='s'),dict(id='custom.axisPlacement',value='right')])]
    if item['title']=='CPU и пул соединений':
        item['fieldConfig']['overrides']=[dict(matcher=dict(id='byName',options='CPU процесса'),properties=[dict(id='unit',value='percentunit'),dict(id='custom.axisPlacement',value='right')])]

# Human-readable assessment sits before the technical charts. Panel IDs of existing views stay stable.
for item in panels:
    if item['gridPos']['y']>=4:
        item['gridPos']['y']+=46

assessment = objects_cte(assessment_cte(compare.split('SELECT component AS часть,')[0]))
summary = assessment+""", ranked AS (
 SELECT l.*,row_number() OVER(PARTITION BY focus_id ORDER BY
   current_value IS NULL,
   CASE WHEN mode='higher' THEN display_value END ASC NULLS LAST,
   CASE WHEN mode<>'higher' THEN display_value END DESC NULLS LAST,
   entity,metric) AS object_rank FROM located l
)
SELECT part AS часть,name AS метрика,
 CASE WHEN count(current_value)=0 THEN 'Нет текущих измерений'
      WHEN mode IN ('context','info') AND min(display_value)<>max(display_value) THEN 'Верхняя граница: ' ELSE '' END ||
 coalesce(max(regexp_replace(object_name,'[(].*$','')) FILTER(WHERE object_rank=1 AND current_value IS NOT NULL),'') AS объект,
 coalesce(max(CASE WHEN source_file IS NOT NULL THEN regexp_replace(rtrim(source_file,'/'),'^.*/','')||
    CASE WHEN source_line IS NOT NULL THEN ':'||source_line::text ELSE '' END
    ELSE 'Агрегат / серия' END) FILTER(WHERE object_rank=1 AND current_value IS NOT NULL),'—') AS "файл / место",
 CASE WHEN count(display_value)=0 THEN '—'
      WHEN mode='higher' THEN round(min(display_value)::numeric,3)::float8::text
      WHEN mode IN ('lower','zero') THEN round(max(display_value)::numeric,3)::float8::text
      WHEN min(display_value)=max(display_value) THEN round(min(display_value)::numeric,3)::float8::text
      ELSE round(min(display_value)::numeric,3)::float8::text||' … '||round(max(display_value)::numeric,3)::float8::text END AS значение,
 display_unit AS "ед.",
 CASE WHEN bool_or(assessment='Критично') THEN 'Критично'
      WHEN bool_or(assessment='Внимание') THEN 'Внимание'
      WHEN bool_or(assessment='Норма') THEN 'Норма'
      WHEN bool_or(assessment='Нужен контекст') THEN 'Нужен контекст'
      WHEN bool_or(assessment='Справочно') THEN 'Справочно' ELSE 'Нет данных' END AS оценка,
 focus_id AS подробнее,
 direction AS "куда двигать",target AS ориентир,
 (count(*) FILTER(WHERE assessment='Критично'))::text||' / '||(count(*) FILTER(WHERE assessment='Внимание'))::text AS "критично / внимание",
 count(current_value) AS объектов,advice AS "что делать",basis AS основание
FROM ranked GROUP BY focus_id,part,name,mode,display_unit,direction,target,advice,basis
ORDER BY CASE WHEN bool_or(assessment='Критично') THEN 0 WHEN bool_or(assessment='Внимание') THEN 1
 WHEN bool_or(assessment='Норма') THEN 2 ELSE 3 END, part,name
"""
overview=table('Оценка метрик — что требует внимания',summary,7,18,
    'Для каждой метрики показаны худшее значение, его конкретный владелец и файл:строка. «Все объекты →» открывает полный список выбранной строки. '
    'Максимум для «снижать», минимум для «повышать»; при равенстве владельца выбираем по имени. '
    'Критично — превышен отображаемый ориентир, а не доказан отказ системы. Пороги проекта предварительные; '
    'пороги Web Vitals относятся к p75. «Нужен контекст» и «Справочно» не означают ошибку. '
    'Доли ошибок и успешных заявок отображаются в процентах. Размеры — в МиБ.')
details=table('Оценка каждого объекта — причины и изменение к базе',assessment+"""
SELECT name AS метрика,regexp_replace(object_name,'[(].*$','') AS объект,
 CASE WHEN source_file IS NOT NULL AND array_length(string_to_array(rtrim(source_file,'/'),'/'),1)>4 THEN
      split_part(source_file,'/',1)||'/'||split_part(source_file,'/',2)||'/…/'||regexp_replace(rtrim(source_file,'/'),'^.*/','')
      ELSE source_location END AS "файл / место",source_line AS "стр.",
 display_value AS значение,display_unit AS "ед.",assessment AS оценка,component AS часть,
 direction AS "куда двигать",target AS ориентир,
 CASE WHEN NOT coalesce(comparable,false) OR current_value IS NULL OR baseline_value IS NULL THEN 'Нельзя сравнить'
      WHEN current_value=baseline_value THEN 'Без изменений'
      WHEN mode IN ('info','context') THEN 'Нужна интерпретация'
      WHEN (mode='lower' AND current_value<baseline_value) OR (mode='higher' AND current_value>baseline_value)
        OR (mode='zero' AND current_value=0) THEN 'Лучше'
      ELSE 'Хуже' END AS "изменение к базе",
 advice AS "что делать",source_location AS "полный путь",object_context AS "состав / детали",entity AS "полный идентификатор",metric AS показатель,basis AS основание,
 CASE WHEN current_status<>'ok' THEN 'Прогон неполный/с ошибкой' ELSE 'Измерение выполнено' END AS полнота
FROM located WHERE ${focus:sqlstring}='' OR focus_id=${focus:sqlstring}
ORDER BY CASE assessment WHEN 'Критично' THEN 0 WHEN 'Внимание' THEN 1 WHEN 'Норма' THEN 2
 WHEN 'Нужен контекст' THEN 3 ELSE 4 END,name,
 CASE WHEN mode='higher' THEN display_value END ASC NULLS LAST,
 CASE WHEN mode<>'higher' THEN display_value END DESC NULLS LAST,component,entity
""",25,25,'Показаны конкретные функции, классы, пакеты, маршруты или сценарии и место из выбранного снимка. Полный путь и сигнатура доступны в колонках «полный путь» и «полный идентификатор» справа. Для циклов и нарушений есть состав / детали. Агрегат модуля не выдаётся за отдельную функцию.')
panel('Как читать оценки', 'text',0,4,24,3,options=dict(mode='markdown',content='''**Норма** — в пределах ориентира · **Внимание** — разобрать · **Критично** — приоритетный риск · **Нужен контекст** — единого оптимума нет · **Справочно** — статистика. **↓** снижать, **↑** повышать. Правила не блокируют деплой.'''))

colors={'Норма':'green','Внимание':'orange','Критично':'red','Нужен контекст':'blue','Справочно':'gray','Нет данных':'gray'}
for item in (overview,details):
    item['fieldConfig']['overrides']=[
        dict(matcher=dict(id='byName',options='оценка'),properties=[
            dict(id='mappings',value=[dict(type='value',options={k:dict(text=k,color=v) for k,v in colors.items()})]),
            dict(id='custom.cellOptions',value=dict(type='color-background',mode='basic')),
            dict(id='custom.width',value=150)]),
        dict(matcher=dict(id='byName',options='метрика'),properties=[dict(id='custom.width',value=250)]),
        dict(matcher=dict(id='byName',options='ориентир'),properties=[dict(id='custom.width',value=330)]),
        dict(matcher=dict(id='byName',options='что делать'),properties=[dict(id='custom.width',value=450)])]
    item['options']['footer']=dict(show=False)
    widths={'часть':125,'значение':110,'ед.':75,'куда двигать':220,'критично / внимание':180,'объектов':110}
    for name,width in widths.items():
        item['fieldConfig']['overrides'].append(dict(matcher=dict(id='byName',options=name),properties=[dict(id='custom.width',value=width)]))
for name,width in {'часть':110,'метрика':210,'объект':250,'файл / место':155,'значение':95,'ед.':60,'оценка':125,'куда двигать':180}.items():
    overview['fieldConfig']['overrides'].append(dict(matcher=dict(id='byName',options=name),properties=[dict(id='custom.width',value=width)]))
details['fieldConfig']['overrides'].append(dict(matcher=dict(id='byName',options='файл / место'),properties=[dict(id='custom.inspect',value=True)]))

detail_url=('/d-solo/sigma-project?orgId=1&panelId='+str(details['id'])+
            '&var-environment=${environment:percentencode}&var-kind=${kind:percentencode}'
            '&var-version=${version:percentencode}&var-baseline=${baseline:percentencode}'
            '&var-focus=${__value.raw}&from=${__from}&to=${__to}')
overview['fieldConfig']['overrides'].append(dict(matcher=dict(id='byName',options='подробнее'),properties=[
    dict(id='custom.width',value=145),
    dict(id='mappings',value=[dict(type='regex',options=dict(pattern='.*',result=dict(text='Все объекты →',color='blue')))]),
    dict(id='links',value=[dict(title='Показать все объекты этой строки',url=detail_url,targetBlank=False)])]))
for item in (overview,details):
    for name,width in {'объект':280,'файл / место':190 if item is overview else 360,'стр.':80}.items():
        item['fieldConfig']['overrides'].append(dict(matcher=dict(id='byName',options=name),properties=[dict(id='custom.width',value=width)]))

if __name__ == '__main__':
    from layouts import make_dashboards
    folder=Path(__file__).resolve().parents[2]/'monitoring/grafana/dashboards'
    folder.mkdir(parents=True,exist_ok=True)
    for name,content in make_dashboards(dashboard).items():
        (folder/name).write_text(json.dumps(content,ensure_ascii=False,indent=2)+'\n')
