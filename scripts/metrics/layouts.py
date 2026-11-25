"""Three focused Grafana screens built with native panels and navigation."""
from copy import deepcopy
from glossary import READING_GUIDE, definition

SQL = dict(type='postgres', uid='history')
PROM = dict(type='prometheus', uid='runtime')
NAV = [('Обзор', 'sigma-project'), ('Код', 'sigma-code'), ('Производительность', 'sigma-performance')]


def latest(sql):
    return sql.replace('WHERE commit_id=${version:sqlstring} AND kind',
                       "WHERE (${version:sqlstring}='__latest__' OR commit_id=${version:sqlstring}) AND kind")


def previous_code(prefix):
    """Overview always follows the latest actual analysis, independently of old URL variables."""
    tail=prefix.split('), baseline_run AS (',1)[1]
    return ("WITH current_run AS (SELECT * FROM runs WHERE kind='code' ORDER BY captured_at DESC LIMIT 1), baseline_run AS ("
            +tail.replace('${baseline:sqlstring}', "'__previous__'"))


def hidden(name, value):
    return dict(name=name, type='constant', hide=2, query=value, current=dict(text=value, value=value))


def variables(kind):
    label="Источник анализа" if kind=='code' else 'Тестовая среда'
    source=dict(name='environment', label=label, type='query', datasource=SQL, refresh=1, options=[], current={},
        query=f"""SELECT CASE environment WHEN 'local' THEN 'Локально' WHEN 'local-benchmark' THEN 'Локальный тест'
        WHEN 'github-actions' THEN 'CI' WHEN 'github-actions-benchmark' THEN 'Тест CI' ELSE environment END AS __text,
        environment AS __value FROM runs WHERE kind='{kind}' GROUP BY environment ORDER BY max(captured_at) DESC""")
    version=dict(name='version', label='Версия', type='query', datasource=SQL, refresh=1, options=[],
        current=dict(text='Последнее измерение', value='__latest__'),
        query=f"""SELECT label AS __text,value AS __value FROM (
        SELECT 'Последнее измерение' AS label,'__latest__' AS value,0 AS rank,NULL::timestamptz AS at
        UNION ALL SELECT left(commit_id,8)||CASE WHEN commit_id LIKE '%dirty%' THEN ' · изменения '||right(commit_id,6) ELSE '' END,
        commit_id,1,max(captured_at) FROM runs WHERE kind='{kind}' AND environment=${{environment:sqlstring}} GROUP BY commit_id
        ) q ORDER BY rank,at DESC""")
    baseline=dict(name='baseline', label='Сравнить с', type='query', datasource=SQL, refresh=1, options=[],
        current=dict(text='Предыдущая сопоставимая', value='__previous__'),
        query=f"""SELECT 'Предыдущая сопоставимая' AS __text,'__previous__' AS __value UNION ALL
        SELECT left(commit_id,8)||CASE WHEN commit_id LIKE '%dirty%' THEN ' · изменения '||right(commit_id,6) ELSE '' END,commit_id
        FROM runs WHERE kind='{kind}' AND environment=${{environment:sqlstring}}
        AND commit_id<>(SELECT commit_id FROM runs WHERE kind='{kind}' AND environment=${{environment:sqlstring}}
          AND (${{version:sqlstring}}='__latest__' OR commit_id=${{version:sqlstring}}) ORDER BY captured_at DESC LIMIT 1)
        GROUP BY commit_id""")
    return [source, hidden('kind',kind), version, baseline,
            dict(name='focus',type='textbox',hide=2,current=dict(text='',value=''),options=[])]


class Screen:
    def __init__(self,uid,title,variables=None):
        self.uid=uid; self.panels=[]; self.next_id=1
        self.data=dict(uid=uid,title=title,schemaVersion=39,version=2,editable=False,refresh='30s',
            timezone='browser',time={'from':'now-30m','to':'now'},timepicker=dict(hidden=True),
            tags=['SigmaBank'],panels=self.panels,templating=dict(list=variables or []),
            links=[dict(type='link',title=('• ' if target==uid else '')+label,url='/d/'+target,
                        targetBlank=False,includeVars=False,keepTime=False) for label,target in NAV])

    def add(self,title,kind,x,y,w,h,targets=None,panel_id=None,**kw):
        number=panel_id or self.next_id; self.next_id=max(self.next_id,number+1)
        panel=dict(id=number,title=title,type=kind,gridPos=dict(x=x,y=y,w=w,h=h),targets=targets or [],**kw)
        self.panels.append(panel); return panel

    def text(self,title,content,y,h=2):
        return self.add(title,'text',0,y,24,h,options=dict(mode='markdown',content=content))

    def table(self,title,query,y,h=10,columns=None,panel_id=None,description=''):
        panel=self.add(title,'table',0,y,24,h,[dict(refId='A',rawSql=latest(query),format='table',datasource=SQL)],
            panel_id=panel_id,datasource=SQL,description=description,
            options=dict(showHeader=True,cellHeight='md',footer=dict(show=False)),
            fieldConfig=dict(defaults=dict(decimals=2,custom=dict(filterable=True,wrapHeaderText=True)),overrides=[]))
        for name,width in (columns or {}).items():
            override(panel,name,{'custom.width':width})
        for name in ('объяснение','направление','ориентир','рекомендация','основание','сравнение',
                     'интерпретация','где','объект','место','полный путь','сигнатура','метрика','показатель'):
            override(panel,name,{'custom.wrapText':True,'custom.inspect':True})
        return panel

    def stat(self,title,query,x,y,w=4,unit='short',prom=False,description='',color=False):
        hints={
            'API · сейчас':'Доступность management endpoint API для Prometheus: 1 — сбор метрик успешен, 0 — недоступен. Состояние бизнес-сценариев проверяется отдельно.',
            'API p95 · тест':'API — время ответа p95', 'API p95':'API — время ответа p95',
            'Заявка p95 · тест':'Заявка — полный путь p95', 'Заявка p95':'Заявка — полный путь p95',
            'Покрытие строк API':'Покрытие строк тестами', 'Покрытие ветвлений API':'Покрытие ветвлений тестами',
            'Ветвления API':'Покрытие ветвлений тестами', 'Циклы · backend':'Циклические зависимости',
            'Циклы backend':'Циклические зависимости', 'Дошли до результата':'Заявки дошли до результата',
            'Ошибки 5xx':'Ответы API 5xx'}
        hint=hints.get(title)
        if hint:
            meaning=definition(hint)[0] if hint!='' and not hint.startswith('Доступность') else hint
            description=meaning+(' '+description if description else '')
        target=dict(refId='A',datasource=PROM if prom else SQL)
        target.update(dict(expr=query,instant=True) if prom else dict(rawSql=latest(query),format='table'))
        return self.add(title,'stat',x,y,w,4,[target],datasource=PROM if prom else SQL,description=description,
            options=dict(textMode='value',colorMode='value' if color else 'none',graphMode='none',
                         reduceOptions=dict(calcs=['lastNotNull'],fields='',values=False)),
            fieldConfig=dict(defaults=dict(unit=unit,decimals=0 if unit=='short' else 1,noValue='Нет данных'),overrides=[]))

    def clone(self,original,x,y,w=12,h=8,title=None):
        copy=deepcopy(original);copy['id']=self.next_id;self.next_id+=1
        copy.update(gridPos=dict(x=x,y=y,w=w,h=h))
        if title:copy['title']=title
        descriptions={
            'API — p50 / p95 / p99':'Время обработки запроса сервером. p50 — середина распределения, p95/p99 — медленные запросы. Исключены SSE, actuator и приём телеметрии. Обычно снижать при той же нагрузке. Без запросов процентиль может отсутствовать.',
            'API — запросы/с и ответы 4xx / 5xx':'Скорость запросов и ответов по группам статусов, в секунду. Это не проценты. 4xx — отказы клиенту, в том числе корректная проверка прав; 5xx — серверные ошибки. Нагрузку не нужно максимизировать ради числа.',
            'Конвейер — p95 выполнения этапов':'Время выполнения одной попытки этапа. Обычно снижать, сохраняя корректность. Очередь, плановые паузы и повторы учитываются отдельно; здесь важны также исходы этапа.',
            'Очередь — ожидают / готовы / выполняются / сбои':'Число задач в состояниях очереди. Ожидают — отложенные до run_at; готовы — можно выполнять; в работе — захвачены воркером; сбои — неуспешные задачи. Само наличие задач нормально; оценивайте накопление и задержки.',
            'Конвейер — очередь, паузы, повторы и полный путь p95':'Разделяет ожидание воркера, назначенные задержки и полный путь. Backoff и демо-паузы намеренны; уменьшать их без анализа не всегда полезно. Полный жизненный путь может включать ручное ожидание.',
            'Интеграции — p95 по источникам и результатам':'Длительность обращений к источникам отдельно по результату. Быстрый ответ с ошибкой не означает улучшение. Сравнивайте одинаковый источник и успешные исходы при сопоставимой нагрузке.',
            'API — ответы по кодам и маршрутам':'Ответы в секунду по HTTP-кодам и шаблонам маршрутов. Например, 401 — нет авторизации, 403 — нет прав, 404 — ресурс не найден, 5xx — ошибка сервера. Ожидаемость 4xx зависит от сценария.',
            'Очередь и ручное ожидание — возраст старейшей задачи':'Как долго ждёт самая старая задача/заявка указанной категории. Ожидание готовой задачи — техническая очередь; ожидание аналитика или клиента — бизнес-процесс с отдельными сроками.',
            'JVM — память и GC':'Использованная heap-память JVM и время пауз сборщика мусора в секунду. Это разные величины: память оценивайте относительно лимита, GC — вместе с задержками. Кратковременный рост памяти до GC закономерен.',
            'CPU и пул соединений':'CPU процесса — доля загрузки; активные и ожидающие соединения БД — количества. Не сравнивайте их как одну единицу. Рост ожидания соединений вместе с задержками может указывать на насыщение пула.',
            'Фронтенды — LCP / INP p75 (мс)':'LCP — появление крупного содержимого; INP — задержка отклика на взаимодействие. Показан p75 по живой телеметрии за интервал, обычно снижать. Без новых наблюдений значение отсутствует; локальный контрольный тест находится в отдельном разделе.',
            'Фронтенды — CLS p75 и ошибки/с':'CLS — безразмерная оценка неожиданных сдвигов расположения; ошибки — количество в секунду. Обе величины обычно снижать. Это разные единицы, не проценты.',
            'Граф зависимостей — рёбра выбранного анализа':'Направление A → B означает, что A использует B. Здесь перечислены уникальные связи выбранного снимка. Состав циклических групп доступен через объекты метрики циклов.',
            'Зависимости между частями проекта':'Узлы — части проекта, направленные рёбра — зависимости. Само наличие связи не является нарушением: важны назначение и согласованные границы.',
            'Условия и полнота измерений':'Методика — версия способа сбора; условия — фиксированные настройки и оборудование. Только успешные снимки с совпадающими отпечатками сравниваются автоматически. Исходный JSON позволяет увидеть причину несовпадения.',
        }
        if original['title'] in descriptions:copy['description']=descriptions[original['title']]
        for target in copy.get('targets',[]):
            if 'rawSql' in target:target['rawSql']=latest(target['rawSql'])
        self.panels.append(copy);return copy

    def bar(self,title,query,x,y,w=12,h=8,unit='short'):
        return self.add(title,'barchart',x,y,w,h,
            [dict(refId='A',rawSql=latest(query),format='table',datasource=SQL)],datasource=SQL,
            options=dict(orientation='horizontal',showValue='always',groupWidth=.65,barWidth=.85,
                         legend=dict(displayMode='list',placement='bottom'),tooltip=dict(mode='single')),
            fieldConfig=dict(defaults=dict(unit=unit,decimals=1,min=0,color=dict(mode='palette-classic')),overrides=[]))

    def collapse(self,title,y,children):
        child_ids={p['id'] for p in children}
        self.panels[:]=[p for p in self.panels if p['id'] not in child_ids]
        return self.add(title,'row',0,y,24,1,collapsed=True,panels=children)


def override(panel,name,properties):
    panel.setdefault('fieldConfig',dict(defaults={},overrides=[])).setdefault('overrides',[]).append(
        dict(matcher=dict(id='byName',options=name),properties=[dict(id=k,value=v) for k,v in properties.items()]))


def grade(panel,field='оценка',priority=False):
    colors={'Норма':'green','Внимание':'orange','Критично':'orange' if priority else 'red','Прогон с ошибкой':'red','Неполный прогон':'orange',
            'Нужен контекст':'blue','Справочно':'gray','Нет данных':'gray'}
    override(panel,field,{'mappings':[dict(type='value',options={k:dict(text=('Высокий' if priority and k=='Критично' else k),color=v) for k,v in colors.items()})],
                          'custom.cellOptions':dict(type='color-text')})


def link(panel,field,url,label='Открыть →'):
    override(panel,field,{'mappings':[dict(type='regex',options=dict(pattern='.*',result=dict(text=label,color='blue')))],
                         'links':[dict(title=label,url=url,targetBlank=False)]})


def number(expression):
    return f"round(({expression})::numeric,2)::float8::text"


def change():
    return """CASE WHEN current_value IS NULL OR baseline_value IS NULL THEN 'Нет базы'
      WHEN current_status<>'ok' OR baseline_status<>'ok' THEN 'Прогон неполный/с ошибкой'
      WHEN NOT coalesce(comparable,false) THEN 'Разные условия'
      WHEN current_value=baseline_value THEN 'Без изменений'
      ELSE CASE WHEN current_value>baseline_value THEN '+' ELSE '' END||
        round((current_value-baseline_value)::numeric,2)::float8::text||
        CASE WHEN unit='percent' THEN ' п.п.' ELSE '' END END"""


def value():
    return number('display_value')+"""||CASE WHEN display_unit='%' THEN '%'
      WHEN display_unit IN ('0…1','пути','уровни','классы','методы','компоненты','модули','циклы','наблюдения','нарушения','ошибки','number','code') THEN ''
      ELSE ' '||display_unit END"""


def details_query(prefix):
    return prefix+f"""
    SELECT regexp_replace(object_name,'[(].*$','') AS объект,
      CASE WHEN source_file IS NOT NULL THEN regexp_replace(rtrim(source_file,'/'),'^.*/','')||
        CASE WHEN source_line IS NOT NULL THEN ':'||source_line::text ELSE '' END ELSE source_location END AS место,
      {value()} AS значение,assessment AS оценка,{change()} AS изменение,
      direction AS направление,source_location AS "полный путь",entity AS сигнатура,
      name AS метрика,target AS ориентир,advice AS рекомендация,basis AS основание,object_context AS "состав зависимостей"
    FROM located WHERE ${{focus:sqlstring}}='' OR focus_id=${{focus:sqlstring}}
    ORDER BY CASE assessment WHEN 'Критично' THEN 0 WHEN 'Внимание' THEN 1 WHEN 'Норма' THEN 2 ELSE 3 END,name,
      CASE WHEN mode='higher' THEN display_value END ASC NULLS LAST,
      CASE WHEN mode<>'higher' THEN display_value END DESC NULLS LAST,entity
    """


def rules_query(prefix):
    return prefix+"""
    SELECT label AS параметр,body AS объяснение FROM (
      SELECT DISTINCT name,mode,direction,target,advice,basis,meaning,example FROM located
      WHERE ${focus:sqlstring}<>'' AND focus_id=${focus:sqlstring}
    ) r CROSS JOIN LATERAL (VALUES
      (1,'Метрика',r.name),(2,'Что измеряет',r.meaning),(3,'Пример',r.example),
      (4,'Направление',r.direction),(5,'Ориентир',r.target),
      (6,'Что проверить',r.advice),(7,'Основание',r.basis)
    ) v(sort,label,body) ORDER BY sort
    """


def row_link(uid,panel_id,overview=False):
    url=f'/d/{uid}?orgId=1&viewPanel=panel-{panel_id}&var-focus=${{__value.raw}}'
    if overview:
        return url+'&var-version=__latest__'
    return url+('&var-environment=${environment:percentencode}&var-version=${version:percentencode}'
                '&var-baseline=${baseline:percentencode}&from=${__from}&to=${__to}')


def explanation_link(panel,field,uid,key):
    """Open long explanations in a full panel instead of a constrained cell tooltip."""
    override(panel,field,{'custom.inspect':False,'links':[dict(title='Полное пояснение',
        url=row_link(uid,26).replace('${__value.raw}','${__data.fields.'+key+'}'),targetBlank=False)]})


def make_dashboards(legacy):
    blocks={p['title']:p for p in legacy['panels']}
    old_summary=blocks['Оценка метрик — что требует внимания']['targets'][0]['rawSql']
    prefix=latest(old_summary.split(', ranked AS (')[0])
    overview_prefix=previous_code(prefix)
    overview=Screen('sigma-project','SigmaBank · Обзор')
    code=Screen('sigma-code','SigmaBank · Код',variables('code'))
    perf=Screen('sigma-performance','SigmaBank · Производительность',variables('performance'))

    # Shared analytical detail views stay available by stable panel IDs, outside the main reading flow.
    for screen in (code,perf):
        detail=screen.table('Конкретные объекты выбранной метрики',details_query(prefix),100,16,
            {'объект':235,'место':220,'значение':110,'оценка':120,'изменение':140,'направление':170},panel_id=25,
            description='Сначала показаны объекты с высоким риском по ориентиру. Справа доступны полный путь, сигнатура и правило оценки.')
        grade(detail)
        rule=screen.table('Пояснение метрики и правило оценки',rules_query(prefix),116,14,{'параметр':160},panel_id=26,
            description='Полное объяснение: текст переносится на новые строки. Если вся панель не помещается по высоте, прокрутите её вниз. Значение ячейки также можно раскрыть значком просмотра.')
        rule['fieldConfig']['defaults']['custom'].update(wrapText=True,inspect=True)
        screen.collapse('Подробности выбранной метрики',90,[detail,rule])

    overview.text('Состояние проекта','Последние измерения и объекты для разбора. Оценки помогают выбрать приоритет; сборки и деплой они не блокируют.',0)
    up=overview.stat('API · сейчас','max(up{job="api"})',0,2,prom=True,color=True)
    up['fieldConfig']['defaults'].update(decimals=0,mappings=[dict(type='value',options={'1':dict(text='Доступен',color='green'),'0':dict(text='Недоступен',color='red')})])
    recent_perf="SELECT id FROM runs WHERE kind='performance' ORDER BY captured_at DESC LIMIT 1"
    def recent(entity,metric):
        return f"SELECT value FROM measurements WHERE run_id=({recent_perf}) AND component='load' AND entity='{entity}' AND metric='{metric}'"
    overview.stat('API p95 · тест',recent('http_req_duration','p(95)'),4,2,unit='ms',description='Последний контрольный прогон; его версия и дата указаны ниже.')
    overview.stat('Заявка p95 · тест',recent('application_total_ms','p(95)'),8,2,unit='ms')
    overview.stat('Ветвления API',overview_prefix+"SELECT current_value FROM located WHERE metric='coverage.branch' AND component='backend' AND entity='api'",12,2,unit='percent')
    overview.stat('На разбор',overview_prefix+"SELECT CASE WHEN count(current_value)>0 THEN count(DISTINCT(component,entity)) FILTER(WHERE assessment='Критично') END FROM located",16,2,description='Число объектов, превысивших предварительный ориентир. Это приоритет просмотра кода, а не число сбоев.')
    overview.stat('Циклы backend',overview_prefix+"SELECT current_value FROM located WHERE metric='cycles' AND component='backend'",20,2)
    context="""WITH recent AS (
      SELECT DISTINCT ON(kind) * FROM runs WHERE kind IN ('code','performance','browser') ORDER BY kind,captured_at DESC
    ) SELECT CASE kind WHEN 'code' THEN 'Анализ кода' WHEN 'performance' THEN 'Нагрузочный тест' ELSE 'Браузерный сценарий' END AS источник,
      CASE environment WHEN 'local' THEN 'Локально' WHEN 'local-benchmark' THEN 'Локальный тест' ELSE environment END AS среда,
      left(commit_id,8)||CASE WHEN commit_id LIKE '%dirty%' THEN ' · изменения '||right(commit_id,6) ELSE '' END AS версия,
      captured_at AS измерено,
      CASE status WHEN 'ok' THEN 'Выполнено' WHEN 'partial' THEN 'Неполные данные' ELSE 'С ошибкой' END AS результат
      FROM recent ORDER BY kind
    """
    source_table=overview.table('Откуда эти данные',context,6,5,{'источник':210,'среда':160,'версия':300,'измерено':170,'результат':160})
    source_table['options']['cellHeight']='sm'
    override(source_table,'измерено',{'unit':'time:DD.MM.YY HH:mm'})
    issues=overview.table('Первые 6 объектов для разбора',overview_prefix+f"""
      SELECT assessment AS приоритет,name AS метрика,regexp_replace(regexp_replace(object_name,'[(].*$',''),'^([a-z][a-z0-9_]*[.])+','')||
        CASE WHEN source_file IS NOT NULL THEN ' · '||regexp_replace(rtrim(source_file,'/'),'^.*/','')||
          CASE WHEN source_line IS NOT NULL THEN ':'||source_line::text ELSE '' END ELSE '' END AS где,
        {value()} AS значение,{change()} AS изменение,focus_id AS разбор
      FROM located WHERE assessment IN ('Критично','Внимание')
      ORDER BY CASE assessment WHEN 'Критично' THEN 0 ELSE 1 END,
        CASE WHEN warning IS NOT NULL AND mode='lower' THEN current_value/nullif(warning,0)
             WHEN warning IS NOT NULL AND mode='higher' THEN warning/nullif(current_value,0) ELSE 0 END DESC NULLS LAST,
        name,entity LIMIT 6
      """,11,10,{'приоритет':110,'метрика':195,'где':340,'значение':100,'изменение':145,'разбор':120},
      description='Это кандидаты для просмотра, а не автоматический приговор коду. Полный список и правила находятся на странице «Код». Если строк нет, объектов за указанными ориентирами не найдено.')
    grade(issues,'приоритет',True);link(issues,'разбор',row_link('sigma-code',25,True),'Разобрать →')
    overview.text('Дальше','[Все показатели кода →](/d/sigma-code) · [Замеры и живые графики →](/d/sigma-performance)',21,2)

    # Code: three meaningful selectors, a compact summary, and on-demand object/rule/history views.
    code.text('Код и архитектура','«Объекты» — функции, классы и файлы. «Что значит» — определение, пример и ориентир. «Как читать» вверху объясняет оценки и сравнение.',0)
    comparison_cte=latest(blocks['Сравнение версий — все метрики']['targets'][0]['rawSql'].split('SELECT component AS часть,')[0])
    context_cte=comparison_cte.split('), comparison AS (')[0]+')'
    code_context=context_cte+"""
      SELECT 'Выбрано' AS роль,left(commit_id,8)||CASE WHEN commit_id LIKE '%dirty%' THEN ' · изменения '||right(commit_id,6) ELSE '' END AS версия,
        captured_at AS измерено,CASE status WHEN 'ok' THEN 'Выполнено' WHEN 'partial' THEN 'Неполные данные' ELSE 'С ошибкой' END AS результат,
        'Условия выбранного анализа' AS сравнение FROM current_run
      UNION ALL SELECT 'База',left(b.commit_id,8)||CASE WHEN b.commit_id LIKE '%dirty%' THEN ' · изменения '||right(b.commit_id,6) ELSE '' END,b.captured_at,
        CASE b.status WHEN 'ok' THEN 'Выполнено' WHEN 'partial' THEN 'Неполные данные' ELSE 'С ошибкой' END,
        CASE WHEN b.status<>'ok' OR c.status<>'ok' THEN 'Прогон неполный или с ошибкой'
             WHEN b.fingerprint=c.fingerprint AND b.methodology=c.methodology THEN 'Можно сравнивать' ELSE 'Другая методика или условия' END
      FROM baseline_run b CROSS JOIN current_run c
      UNION ALL SELECT 'База','—',NULL::timestamptz,'Нет измерения',
        'Нет сопоставимой базы'
      WHERE NOT EXISTS(SELECT 1 FROM baseline_run)
    """
    code_context_panel=code.table('Выбранный анализ и база',code_context,2,4,{'роль':110,'версия':305,'измерено':170,'результат':150,'сравнение':330})
    code_context_panel['options']['cellHeight']='sm'
    override(code_context_panel,'измерено',{'unit':'time:DD.MM.YY HH:mm'})
    for i,(title,sql,unit) in enumerate([
        ('Покрытие строк API',"SELECT current_value FROM located WHERE metric='coverage.line' AND component='backend' AND entity='api'",'percent'),
        ('Покрытие ветвлений API',"SELECT current_value FROM located WHERE metric='coverage.branch' AND component='backend' AND entity='api'",'percent'),
        ('Функций со сложностью >20',"SELECT CASE WHEN count(current_value) FILTER(WHERE metric='complexity')>0 THEN count(*) FILTER(WHERE metric='complexity' AND current_value>20) END FROM located",'short'),
        ('Циклы · backend',"SELECT current_value FROM located WHERE metric='cycles' AND component='backend'",'short')]):
        code.stat(title,prefix+sql,i*6,6,w=6,unit=unit)
    compact=prefix+""", ranked AS (
      SELECT *,row_number() OVER(PARTITION BY focus_id ORDER BY current_value IS NULL,
        CASE WHEN mode='higher' THEN display_value END ASC NULLS LAST,
        CASE WHEN mode<>'higher' THEN display_value END DESC NULLS LAST,entity,metric) AS object_rank FROM located
    ) SELECT part AS часть,CASE name
      WHEN 'CBO — зависимости класса' THEN 'CBO · зависимости класса'
      WHEN 'LCOM4 — единство обязанностей' THEN 'LCOM4 · связность класса'
      WHEN 'RFC — охват вызываемых методов' THEN 'RFC · вызываемые методы'
      ELSE name END AS метрика,
      CASE WHEN mode='higher' THEN round(min(display_value)::numeric,2)::float8::text
        ELSE round(max(display_value)::numeric,2)::float8::text END||CASE WHEN display_unit='%' THEN '%'
          WHEN display_unit IN ('0…1','пути','уровни','классы','методы','компоненты','модули','циклы','наблюдения','нарушения','ошибки','number','code') THEN ''
          ELSE ' '||display_unit END AS значение,
      CASE WHEN bool_or(assessment='Критично') THEN 'Критично' WHEN bool_or(assessment='Внимание') THEN 'Внимание'
        WHEN bool_or(assessment='Норма') THEN 'Норма' WHEN bool_or(assessment='Нужен контекст') THEN 'Нужен контекст'
        WHEN bool_or(assessment='Справочно') THEN 'Справочно' ELSE 'Нет данных' END AS оценка,
      max(regexp_replace(object_name,'[(].*$','')) FILTER(WHERE object_rank=1) AS где,
      focus_id AS объекты,focus_id AS правило,focus_id AS explain_id
      FROM ranked GROUP BY focus_id,part,name,mode,display_unit
      ORDER BY CASE WHEN bool_or(assessment='Критично') THEN 0 WHEN bool_or(assessment='Внимание') THEN 1
        WHEN bool_or(assessment='Норма') THEN 2 ELSE 3 END,part,name
    """
    metrics=code.table('Метрики кода · от проблем к справочным данным',compact,10,15,
        {'часть':110,'метрика':240,'значение':115,'оценка':135,'где':270,'объекты':110,'правило':100},
        description='Для показателей «снижать» показан максимум, для покрытия — минимум. Контекстные характеристики не имеют общего оптимума. Для них число служит ориентиром для перехода к полному списку.')
    grade(metrics);link(metrics,'объекты',row_link('sigma-code',25),'Объекты →');link(metrics,'правило',row_link('sigma-code',26),'Что значит →')
    override(metrics,'правило',{'custom.width':125})
    override(metrics,'explain_id',{'custom.hideFrom.viz':True})
    explanation_link(metrics,'метрика','sigma-code','explain_id')
    # Place the distribution before the metrics without expanding the initial stat strip.
    distribution=code.table('Распределение сложности функций',prefix+"""
      SELECT part AS часть,count(*) FILTER(WHERE metric='complexity') AS функций,
        count(*) FILTER(WHERE metric='complexity' AND current_value<=10) AS "≤10",
        count(*) FILTER(WHERE metric='complexity' AND current_value>10 AND current_value<=20) AS "11–20",
        count(*) FILTER(WHERE metric='complexity' AND current_value>20) AS ">20",
        round(100.0*count(*) FILTER(WHERE metric='complexity' AND current_value>20)/
          nullif(count(*) FILTER(WHERE metric='complexity'),0),2)::float8 AS "доля >20, %",
        count(*) FILTER(WHERE metric='nesting' AND current_value>5) AS "вложенность >5"
      FROM located WHERE current_value IS NOT NULL AND metric IN ('complexity','nesting') GROUP BY part ORDER BY part
    """,10,6,{'часть':170,'функций':150,'≤10':120,'11–20':120,'>20':120,'доля >20, %':180,'вложенность >5':190},
        description='Каждая функция считается один раз в своей части проекта. Сложность: ≤10 — ориентир, 11–20 — внимание, >20 — высокий риск. Доля показывает распространённость, а не только худший метод; это не процент сломанного кода.')
    distribution['options']['cellHeight']='sm'
    distribution['fieldConfig']['defaults']['decimals']=0
    override(distribution,'доля >20, %',{'decimals':2,'unit':'percent'})
    history_runs=comparison_cte+""", history_runs AS (
      SELECT r.* FROM runs r CROSS JOIN current_run c WHERE r.kind=c.kind AND r.environment=c.environment
      AND r.fingerprint=c.fingerprint AND r.methodology=c.methodology AND r.status='ok' ORDER BY r.captured_at DESC LIMIT 10
    ) """
    history_label="to_char(r.captured_at AT TIME ZONE 'Europe/Moscow','DD.MM HH24:MI')||' · '||right(r.commit_id,6)"
    coverage_history=code.bar('Покрытие API · последние сопоставимые анализы',history_runs+f"""
      SELECT {history_label} AS версия,max(m.value) FILTER(WHERE m.metric='coverage.line') AS строки,
        max(m.value) FILTER(WHERE m.metric='coverage.branch') AS ветвления
      FROM history_runs r JOIN measurements m ON m.run_id=r.id AND m.component='backend' AND m.entity='api'
        AND m.metric IN ('coverage.line','coverage.branch') GROUP BY r.id,r.captured_at,r.commit_id ORDER BY r.captured_at
    """,0,27,h=10,unit='percent')
    cycle_history=code.bar('Циклы · последние сопоставимые анализы',history_runs+f"""
      SELECT {history_label} AS версия,max(m.value) FILTER(WHERE m.component='backend') AS backend,
        max(m.value) FILTER(WHERE m.component='frontend') AS frontend
      FROM history_runs r JOIN measurements m ON m.run_id=r.id AND m.metric='cycles'
      GROUP BY r.id,r.captured_at,r.commit_id ORDER BY r.captured_at
    """,12,27,h=10)
    edges=code.clone(blocks['Граф зависимостей — рёбра выбранного анализа'],0,37,24,10)
    for target in edges['targets']:
        target['rawSql']=target['rawSql'].replace("SELECT e->>'from'", "SELECT DISTINCT e->>'from'")
    graph=code.clone(blocks['Зависимости между частями проекта'],0,47,24,12)
    raw=code.clone(blocks['Сравнение версий — все метрики'],0,59,24,15)
    conditions=code.clone(blocks['Условия и полнота измерений'],0,74,24,8)
    code.collapse('История, зависимости и исходные значения',26,[coverage_history,cycle_history,edges,graph,raw,conditions])

    # Performance: test results are selected explicitly; live telemetry is an independent collapsed section.
    perf.text('Контрольные прогоны','Отдельный тестовый стенд. Новые серии: 3 повтора с чистой БД и прогревом. Время — медиана повторов, ошибки — худшая доля. Ниже — диапазон. «Как читать» объясняет термины.',0,3)
    perf_context=perf.table('Прогон и база сравнения',code_context.replace('Условия выбранного анализа','Контрольный прогон'),3,4,{'роль':110,'версия':305,'измерено':170,'результат':150,'сравнение':330})
    perf_context['options']['cellHeight']='sm'
    override(perf_context,'измерено',{'unit':'time:DD.MM.YY HH:mm'})
    for i,(title,entity,metric,unit) in enumerate([
        ('API p95','http_req_duration','p(95)','ms'),('Заявка p95','application_total_ms','p(95)','ms'),
        ('Дошли до результата','application_completed','rate','percentunit'),('Ошибки 5xx','api_5xx','rate','percentunit')]):
        perf.stat(title,comparison_cte+f"SELECT value FROM measurements WHERE run_id=(SELECT id FROM current_run) AND component='load' AND entity='{entity}' AND metric='{metric}'",i*6,7,w=6,unit=unit)
    test_table=prefix+"""
      SELECT CASE entity WHEN 'http_req_duration' THEN 'API · '||replace(replace(metric,'(',''),')','') WHEN 'application_total_ms' THEN 'Заявка · p95'
        WHEN 'application_completed' THEN 'Дошли до результата' WHEN 'api_5xx' THEN 'Ответы 5xx' WHEN 'api_4xx' THEN 'Ответы 4xx'
        ELSE 'Запросов в секунду' END AS показатель,
        round((current_value*CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN 100 ELSE 1 END)::numeric,2)::float8::text||
          CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN '%' WHEN entity IN ('http_req_duration','application_total_ms') THEN ' мс' ELSE ' /с' END AS выбрано,
        CASE WHEN comparable THEN round((baseline_value*CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN 100 ELSE 1 END)::numeric,2)::float8::text||
          CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN '%' WHEN entity IN ('http_req_duration','application_total_ms') THEN ' мс' ELSE ' /с' END ELSE '—' END AS база,
        CASE WHEN baseline_value IS NULL THEN 'Нет базы'
          WHEN current_status<>'ok' OR baseline_status<>'ok' THEN 'Прогон неполный/с ошибкой'
          WHEN NOT coalesce(comparable,false) THEN 'Разные условия'
          WHEN current_value=baseline_value THEN 'Без изменений'
          ELSE CASE WHEN current_value>baseline_value THEN '+' ELSE '' END||round(((current_value-baseline_value)*
            CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN 100 ELSE 1 END)::numeric,2)::float8::text||
            CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN ' п.п.' WHEN entity IN ('http_req_duration','application_total_ms') THEN ' мс' ELSE ' /с' END END AS изменение,
        direction AS направление,CASE current_status WHEN 'failed' THEN 'Прогон с ошибкой' WHEN 'partial' THEN 'Неполный прогон' ELSE assessment END AS оценка,
        focus_id AS пояснение,focus_id AS explain_id
      FROM located WHERE component='load' AND (
        (entity='http_req_duration' AND metric IN ('p(50)','p(95)','p(99)')) OR
        (entity='application_total_ms' AND metric='p(95)') OR
        (entity IN ('application_completed','api_5xx','api_4xx','http_reqs') AND metric='rate'))
      ORDER BY CASE entity WHEN 'http_req_duration' THEN 0 WHEN 'application_total_ms' THEN 1 WHEN 'application_completed' THEN 2
        WHEN 'api_5xx' THEN 3 WHEN 'api_4xx' THEN 4 ELSE 5 END,metric
    """
    performance_table=perf.table('Ключевые результаты · одинаковые условия',test_table,11,15,
        {'показатель':180,'выбрано':130,'база':130,'изменение':140,'направление':230,'оценка':140,'пояснение':120},description='Разница выводится только при совпадении методики и условий и успешных прогонах. Время — медиана повторов. Оценки используют предварительные ориентиры проекта, а не согласованный SLA.')
    grade(performance_table);link(performance_table,'пояснение',row_link('sigma-performance',26),'Что значит →')
    override(performance_table,'explain_id',{'custom.hideFrom.viz':True})
    explanation_link(performance_table,'показатель','sigma-performance','explain_id')
    stats_cte=comparison_cte+""", repeated_statistics AS (
      SELECT d.run_id,s->>'entity' AS entity,s->>'metric' AS metric,s->>'component' AS component,
        (s->>'min')::float8 AS low,(s->>'max')::float8 AS high,(s->>'samples')::int AS samples
      FROM details d,LATERAL jsonb_array_elements(coalesce(d.payload->'statistics','[]'::jsonb)) s
      WHERE d.run_id IN (SELECT id FROM current_run UNION ALL SELECT id FROM baseline_run)
    ), spread AS (
      SELECT c.*,a.low,a.high,a.samples,b.low AS base_low,b.high AS base_high,b.samples AS base_samples
      FROM comparison c LEFT JOIN repeated_statistics a ON a.run_id=(SELECT id FROM current_run)
        AND (a.component,a.entity,a.metric)=(c.component,c.entity,c.metric)
      LEFT JOIN repeated_statistics b ON b.run_id=(SELECT id FROM baseline_run)
        AND (b.component,b.entity,b.metric)=(c.component,c.entity,c.metric)
    ) """
    def range_value(low,high):
        factor="CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN 100 ELSE 1 END"
        return (f"round(({low}*{factor})::numeric,2)::float8::text||' … '||round(({high}*{factor})::numeric,2)::float8::text||"
                "CASE WHEN entity IN ('application_completed','api_5xx','api_4xx') THEN '%' WHEN entity='http_reqs' THEN ' /с' ELSE ' мс' END")
    spread_table=perf.table('Разброс повторов · насколько устойчив результат',stats_cte+f"""
      SELECT CASE entity WHEN 'http_req_duration' THEN 'API · p95' WHEN 'application_total_ms' THEN 'Заявка · p95'
        WHEN 'application_completed' THEN 'Дошли до результата' WHEN 'api_5xx' THEN 'Ответы 5xx'
        WHEN 'api_4xx' THEN 'Ответы 4xx' ELSE 'Запросов в секунду' END AS показатель,
        CASE WHEN samples>=3 THEN {range_value('low','high')} ELSE 'Разброс не измерен' END AS выбрано,
        CASE WHEN comparable AND base_samples>=3 THEN {range_value('base_low','base_high')} ELSE '—' END AS база,
        coalesce(samples,CASE WHEN current_value IS NOT NULL THEN 1 ELSE 0 END) AS повторов,
        CASE WHEN current_value IS NULL THEN 'Нет измерения'
          WHEN current_status<>'ok' THEN 'Прогон неполный или с ошибкой'
          WHEN coalesce(samples,1)<3 THEN 'Одиночный замер; уверенности мало'
          WHEN baseline_value IS NULL THEN 'Нет сопоставимой базы'
          WHEN NOT coalesce(comparable,false) THEN 'Сравнение недоступно'
          WHEN coalesce(base_samples,1)<3 THEN 'У базы мало повторов'
          WHEN low<=base_high AND high>=base_low THEN 'Диапазоны пересекаются'
          ELSE 'Диапазоны раздельны; подтвердите серией' END AS интерпретация
      FROM spread WHERE component='load' AND (
        (entity IN ('http_req_duration','application_total_ms') AND metric='p(95)') OR
        (entity IN ('application_completed','api_5xx','api_4xx','http_reqs') AND metric='rate'))
      ORDER BY CASE entity WHEN 'http_req_duration' THEN 0 WHEN 'application_total_ms' THEN 1
        WHEN 'application_completed' THEN 2 WHEN 'api_5xx' THEN 3 WHEN 'api_4xx' THEN 4 ELSE 5 END
    """,22,9,{'показатель':210,'выбрано':205,'база':205,'повторов':95,'интерпретация':360},
        description='Минимум … максимум по независимым повторам. Это наблюдаемый диапазон, а не доверительный интервал и не доказательство влияния коммита. Совпадение условий не исключает фоновую нагрузку. Для старых одиночных замеров разброс неизвестен.')
    override(spread_table,'повторов',{'decimals':0})
    override(spread_table,'интерпретация',{'custom.wrapText':True})
    for i,(title,entity) in enumerate([('API p95 · сопоставимые прогоны','http_req_duration'),('Заявка p95 · сопоставимые прогоны','application_total_ms')]):
        perf.bar(title,history_runs+f"""
          SELECT {history_label} AS версия,m.value AS p95 FROM history_runs r JOIN measurements m ON m.run_id=r.id
          AND m.entity='{entity}' AND m.metric='p(95)' ORDER BY r.captured_at
        """,i*12,22,unit='ms')
    browser=perf.table('Интерфейсы · последний браузерный замер этой версии',comparison_cte+""", browser_run AS (
      SELECT b.* FROM runs b,current_run c WHERE b.kind='browser' AND b.commit_id=c.commit_id AND b.environment=c.environment
      ORDER BY b.captured_at DESC LIMIT 1
    ) SELECT CASE component WHEN 'client-web' THEN 'Кабинет клиента' WHEN 'bank-web' THEN 'Рабочее место банка' ELSE component END AS интерфейс,
      entity AS показатель,round(max(value) FILTER(WHERE metric='p75')::numeric,3)::float8::text||
      CASE WHEN entity IN ('LCP','INP') THEN ' мс' ELSE '' END AS p75,
      max(value) FILTER(WHERE metric='samples') AS образцов
      FROM measurements WHERE run_id=(SELECT id FROM browser_run) AND entity IN ('LCP','INP','CLS') AND metric IN ('p75','samples')
      GROUP BY component,entity ORDER BY component,entity
    """,32,10,{'интерфейс':350,'показатель':230,'p75':220,'образцов':200},description='LCP — время появления крупного содержимого (мс), INP — отклик на взаимодействие (мс), CLS — неожиданные сдвиги расположения (без единицы). Все обычно снижать. p75: 75% наблюдений имеют значение не выше показанного. Пять образцов — предварительная оценка. Это данные выбранного коммита и среды; отсутствие замера не означает нулевой отклик.')
    perf.collapse('Интерфейсы · LCP, INP и CLS',31,[browser])
    override(browser,'образцов',{'decimals':0})
    live_banner=perf.text('Основной стенд · сейчас','Этот раздел показывает живой основной стенд. Выбор версии контрольного прогона на эти графики не влияет. Пустая задержка при отсутствии запросов не означает отказ сервиса.',33,3)
    live_panels=[live_banner]
    names=[
      'API — p50 / p95 / p99','API — запросы/с и ответы 4xx / 5xx',
      'Конвейер — p95 выполнения этапов','Очередь — ожидают / готовы / выполняются / сбои',
      'Конвейер — очередь, паузы, повторы и полный путь p95','Интеграции — p95 по источникам и результатам',
      'API — ответы по кодам и маршрутам','Очередь и ручное ожидание — возраст старейшей задачи']
    for i,name in enumerate(names):live_panels.append(perf.clone(blocks[name],i%2*12,36+i//2*8))
    perf.collapse('Основной стенд · живые запросы, очередь и интеграции',32,live_panels)
    resources=[perf.clone(blocks[name],i%2*12,34+i//2*8) for i,name in enumerate([
      'JVM — память и GC','CPU и пул соединений','Фронтенды — LCP / INP p75 (мс)','Фронтенды — CLS p75 и ошибки/с'])]
    perf.collapse('Основной стенд · ресурсы и браузерная телеметрия',33,resources)
    technical=[perf.clone(blocks['Условия и полнота измерений'],0,35,24,8),
               perf.clone(blocks['Сравнение версий — все метрики'],0,43,24,15)]
    repeat_rows=perf.table('Каждый повтор · исходные результаты',comparison_cte+"""
      SELECT (r->>'index')::int AS повтор,r->>'status' AS результат,
        max((m->>'value')::float8) FILTER(WHERE m->>'entity'='http_req_duration' AND m->>'metric'='p(95)') AS "API p95, мс",
        max((m->>'value')::float8) FILTER(WHERE m->>'entity'='application_total_ms' AND m->>'metric'='p(95)') AS "заявка p95, мс",
        100*max((m->>'value')::float8) FILTER(WHERE m->>'entity'='application_completed' AND m->>'metric'='rate') AS "результат, %",
        100*max((m->>'value')::float8) FILTER(WHERE m->>'entity'='api_5xx' AND m->>'metric'='rate') AS "5xx, %"
      FROM details d,LATERAL jsonb_array_elements(coalesce(d.payload->'repetitions','[]'::jsonb)) r,
        LATERAL jsonb_array_elements(r->'measurements') m WHERE d.run_id=(SELECT id FROM current_run)
        AND m->>'component'='load' GROUP BY r->>'index',r->>'status' ORDER BY повтор
    """,58,8,description='Сохранённые измерения каждого повтора выбранной серии. У старых одиночных прогонов этой таблицы нет. Все исходные серии находятся в сохранённом снимке details.repetitions.')
    override(repeat_rows,'повтор',{'decimals':0})
    technical.append(repeat_rows)
    perf.collapse('Условия прогонов и все исходные значения',34,technical)
    for screen in (code,perf):
        # Keep analytical rows below the visible sections, including when another collapsed row is opened.
        row=next(p for p in screen.panels if p['title']=='Подробности выбранной метрики')
        row['gridPos']['y']=27 if screen is code else 35
        for i,child in enumerate(row['panels']):
            child['gridPos']['y']=row['gridPos']['y']+1+(16 if i else 0)
    def shift(panels,start,delta,except_id):
        for panel in panels:
            if panel['id']!=except_id and panel['gridPos']['y']>=start:
                panel['gridPos']['y']+=delta
            shift(panel.get('panels',[]),start,delta,except_id)
    shift(code.panels,10,6,distribution['id'])
    shift(perf.panels,22,9,spread_table['id'])
    shift(perf.panels,22,4,None)
    for screen,y in ((overview,24),(code,34),(perf,49)):
        help_panel=screen.add('Как читать метрики и сравнение','text',0,y+1,24,32,panel_id=20,
            options=dict(mode='markdown',content=READING_GUIDE))
        screen.collapse('Как читать метрики и сравнение',y,[help_panel])
        screen.data['links'].append(dict(type='link',title='Как читать',url=f'/d/{screen.uid}?viewPanel=panel-20',
                                       includeVars=True,keepTime=True,targetBlank=False))
    return {'project.json':overview.data,'code.json':code.data,'performance.json':perf.data}
