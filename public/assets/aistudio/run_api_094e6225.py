import uvicorn
from app.config import HOST,PORT
from app.api import app
if __name__=='__main__': uvicorn.run(app,host=HOST,port=PORT,log_level='info')
