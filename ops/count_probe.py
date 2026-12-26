"""Exercise blind counts only against the ephemeral trial database."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

TEAM = 'count-canary'


def require(ok, message):
    if not ok:
        raise RuntimeError('Stock count: '+message)


def ledger(base, admin, call, resource, count_id=None):
    report=call(base+f'resources/{resource}/ledger',admin)[1]
    balance=report['balance']
    total=35 if count_id is not None else 37
    require(balance['opening']==40 and balance['expected']==balance['total']==total
            and balance['reserved']==balance['expectedReserved']==5, 'balance or reservation changed')
    require([e['delta'] for e in report['entries']]==[-3], 'adjustment mixed into fulfilment')
    changes=[(e['countId'],e['delta']) for e in report['adjustments']]
    require(changes==([] if count_id is None else [(count_id,-2)]), 'wrong adjustment history')
    doc,=call(base+'documents',admin)[1]
    require(doc['fulfilled']==3 and doc['version']==3 and doc['status']=='APPROVED',
            'stock count changed original issue')


def verify(api, admin, counter, user_id, other, call, mutate, live=None):
    team=call(api+'/flow/tenants',admin,dict(name=TEAM))[1]['id']
    if live:
        live.start(team)
    base=api+f'/flow/{team}/'
    stock=call(base+'resources',admin,dict(kind='STOCK',name='blind-count',total=40))[1]['id']
    start=f'resources/{stock}/counts'

    def grant(role):
        call(base+'members',admin,dict(userId=user_id,role=role,org='总部'))

    def open_count(key):
        opened=call(base+start,counter,dict(requestId=key))[1]
        require(opened['status']=='OPEN' and opened['counterId']==user_id
                and opened['resourceId']==stock, 'incorrect count owner or state')
        visible=next(r for r in call(base+'counts',counter)[1] if r['id']==opened['id'])
        for row in (opened,visible):
            require(not {'bookTotal','bookReserved','total','reserved'}.intersection(row),
                    'blind count disclosed book values')
        return 'counts/'+str(opened['id'])

    def submit(path, value, expected='PENDING'):
        row=call(base+path,counter,dict(action='SUBMIT',counted=value,note='现场复点'))[1]
        require(row['status']==expected, 'unexpected submission state')

    approve=dict(action='APPROVE')
    reject=dict(action='REJECT')
    grant('MEMBER')
    call(base+start,counter,dict(requestId='denied'),expected=403)
    call(base+'counts',counter,expected=403)
    call(other+start,admin,dict(requestId='foreign'),expected=404)
    grant('ADMIN')
    first=open_count('first')
    require(open_count('first')==first, 'open replay allocated another count')
    submit(first,39)
    submit(first,39)
    call(base+first,counter,dict(action='SUBMIT',counted=40,note='现场复点'),expected=409)
    call(base+first,counter,approve,expected=403)
    call(other+first,admin,approve,expected=404)
    require(call(base+first,admin,reject)[1]['status']=='REJECTED','reject failed')
    grant('MANAGER')
    hidden=call(base+start,admin,dict(requestId='admin-only'))[1]
    require(all(r['id']!=hidden['id'] for r in call(base+'counts',counter)[1]),
            'manager saw another counter history')
    call(base+'counts/'+str(hidden['id']),counter,dict(action='SUBMIT',counted=40,note='代填'),expected=403)

    before_hold=open_count('before-hold')
    issue=call(base+'documents',counter,dict(type='STOCK',title='count-probe',requestId='hold',
                                             quantity=8,resourceId=stock))[1]
    hidden_result=call(base+'counts/'+str(hidden['id']),admin,dict(action='SUBMIT',counted=40,note='复点'))[1]
    require(hidden_result['status']=='STALE','admin count did not detect changed reservation')
    submit(before_hold,38,'STALE')
    path=base+f"documents/{issue['id']}/actions"
    call(path,admin,dict(action='APPROVE',requestId='approve',version=1))
    stale=open_count('before-issue')
    submit(stale,38)
    call(path,admin,dict(action='COMPLETE',requestId='issue',version=2,quantity=3))
    require(call(base+stale,admin,approve)[1]['status']=='STALE','approved obsolete count')
    low=open_count('below-reserved')
    submit(low,4)
    call(base+low,admin,approve,expected=409)
    call(base+low,admin,reject)
    final=open_count('recount')
    submit(final,35)
    call(base+final,counter,approve,expected=403)

    # Root-only DDL callback from mysql_probe, bound to the fresh probe_trial schema.
    # Fail the last write after both adjustment INSERT and balance UPDATE.
    mutate("CREATE TRIGGER count_probe_stop BEFORE UPDATE ON flow_stock_count FOR EACH ROW "
           "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='probe adjustment failure'; SELECT 1")
    try:
        call(base+final,admin,approve,expected=500)
    finally:
        mutate("DROP TRIGGER count_probe_stop; SELECT 1")
    record=next(r for r in call(base+'counts',admin)[1] if r['id']==int(final.split('/')[1]))
    require(record['status']=='PENDING','failed adjustment changed review state')
    ledger(base,admin,call,stock)
    if live:
        live.wait('firing')
    gate=Barrier(2)

    def confirm(_):
        gate.wait(timeout=10)
        return call(base+final,admin,approve)[1]['status']

    with ThreadPoolExecutor(2) as pool:
        require(list(pool.map(confirm,range(2)))==['APPROVED']*2,'approval race failed')
    verify_result(base,admin,counter,call)
    if live:
        live.wait('resolved')
    print('COUNT_PASS self_review=403 foreign=404 stale_submit=2 stale_review=1 reserved_floor=409 '
          'injected_failure=500 concurrent_approvals=2 adjustments=1 total=35 reserved=5 fulfilled=3',flush=True)


def verify_result(base,admin,counter,call):
    approved,=[r for r in call(base+'counts',admin)[1] if r['status']=='APPROVED']
    require(approved['counterId']!=approved['reviewerId'] and approved['reviewerId'] is not None
            and (approved['bookTotal'],approved['bookReserved'],approved['counted'])==(37,5,35),
            'review attribution or book snapshot mismatch')
    require(any(r['id']==approved['id'] for r in call(base+'counts',counter)[1]),'missing own history')
    ledger(base,admin,call,approved['resourceId'],approved['id'])
    return approved


def verify_restored(api,admin,counter,call):
    team,=[t for t in call(api+'/flow/tenants',admin)[1] if t['name']==TEAM]
    base=api+f"/flow/{team['id']}/"
    approved=verify_result(base,admin,counter,call)
    call(base+f"counts/{approved['id']}",admin,dict(action='APPROVE'))
    require(verify_result(base,admin,counter,call)==approved,'restored replay changed review')
    print('COUNT_RESTORE_PASS replay=APPROVED adjustments=1 delta=-2 total=35 reserved=5 fulfilled=3',flush=True)
