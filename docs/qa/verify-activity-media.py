"""PostgreSQL 16 regression for the production association query. Dedicated local container only."""
from pathlib import Path
import json,re,subprocess,uuid

CONTAINER='qstory-qa11-media-pg'
ROOT=Path(__file__).resolve().parents[2]
def sql(query):
    return subprocess.check_output(['docker','exec','-i',CONTAINER,'psql','-U','postgres','-v','ON_ERROR_STOP=1','-At'],input=query.encode()).decode().strip()
source=(ROOT/'src/main/java/com/qstory/backend/playsession/service/PlaySessionService.java').read_text(encoding='utf8')
block=source.split('var rows = jdbc.queryForList(',1)[1].split('UUID.class',1)[0]
query=''.join(json.loads(x) for x in re.findall(r'"(?:[^"\\]|\\.)*"',block))
for i in range(query.count('?')):query=query.replace('?',f'${i+1}',1)
session,owner,child,other=[str(uuid.uuid4()) for _ in range(4)]
sql('DROP TABLE IF EXISTS play_turn,realtime_image,play_session;')
sql('CREATE TABLE play_session(id uuid,user_id uuid,story_id text,child_id uuid,tutor_student_id uuid,lesson_id uuid);')
sql(f"INSERT INTO play_session VALUES('{session}','{owner}','SLEEP','{child}',NULL,NULL)")
def check(user=owner,story='SLEEP',learner=child,student='NULL',lesson='NULL'):
    return sql(f"PREPARE assoc(uuid,uuid,text,uuid,uuid,uuid) AS {query}; EXECUTE assoc('{session}','{user}','{story}','{learner}',{student},{lesson});").splitlines()[-1]
assert check()==session
assert check(user=other)=='PREPARE'
assert check(story='HG')=='PREPARE'
assert check(learner=other)=='PREPARE'
assert check(student=f"'{other}'")=='PREPARE'
assert check(lesson=f"'{other}'")=='PREPARE'
# The image join must never resolve a job from another session, book, or image kind.
sql('CREATE TABLE play_turn(session_id uuid,result_visual_id text,seq integer default 1); CREATE TABLE realtime_image(id uuid,session_id uuid,story_id text,kind text,image_url text,status text);')
job=str(uuid.uuid4())
sql(f"INSERT INTO play_turn(session_id,result_visual_id) VALUES('{session}','realtime:{job}'); INSERT INTO realtime_image VALUES('{job}','{session}','SLEEP','ATTEMPT','https://image.test/a.png','READY')")
fragment=source.split('"select t.*, r.image_url as result_image_url',1)[1].split('sessionId, ownerUserId',1)[0]
joined='select t.*, r.image_url as result_image_url'+fragment.split('"',1)[0]
joined+=''.join(json.loads(x) for x in re.findall(r'"(?:[^"\\]|\\.)*"',fragment.split('"',1)[1]))
# Take only the actual SQL; lambdas contain no strings here.
joined=joined.replace('?',f"'{session}'",1).replace('?',f"'{owner}'",1)
assert 'https://image.test/a.png' in sql(joined)
for field,value in [('session_id',other),('story_id','HG'),('kind','ACTIVITY')]:
    sql(f"UPDATE realtime_image SET {field}='{value}'")
    assert 'https://image.test/a.png' not in sql(joined)
    sql(f"UPDATE realtime_image SET session_id='{session}',story_id='SLEEP',kind='ATTEMPT'")
print('Passed: exact owner/story/learner association, mismatched owner/story/child/student/lesson excluded, image join scoped to session/story/kind')
